# ruff: noqa: F811, F401
"""A daily spending ceiling for the whole checker worker, next to the cap of each lab."""

import argparse
from datetime import timedelta

import psycopg
import pytest
from test_worker import (
    LEASE,
    RecordingClient,
    database,
    db,
    findings,
    other_submission,
    seed,
    spend,
    violation_answer,
)

from checker import worker as worker_module
from checker.cost_cap import DEFAULT_DAILY_CAP_USD, daily_cap_from_env, daily_cap_reached
from checker.model_judge import GeminiJudge
from checker.worker import CheckWorker

Db = psycopg.Connection[tuple[object, ...]]


def run(database: dict[str, object], client: RecordingClient, cap: float | None) -> str:
    judge = GeminiJudge(client, ["fake-model"], rpm=0)
    return CheckWorker(database, judge, lease=LEASE, daily_cap_usd=cap).run_once()


def test_the_default_is_small_and_the_variable_changes_it() -> None:
    assert 0 < DEFAULT_DAILY_CAP_USD <= 2.0
    assert daily_cap_from_env({}) == DEFAULT_DAILY_CAP_USD
    assert daily_cap_from_env({"CHECKER_DAILY_COST_CAP_USD": "0.25"}) == 0.25
    assert daily_cap_from_env({"CHECKER_DAILY_COST_CAP_USD": " 3 "}) == 3.0
    assert daily_cap_from_env({"CHECKER_DAILY_COST_CAP_USD": "0"}) == 0.0


@pytest.mark.parametrize("raw", ["", "abc", "-1", "nan", "inf"])
def test_a_bad_value_falls_back_to_the_default(raw: str) -> None:
    assert daily_cap_from_env({"CHECKER_DAILY_COST_CAP_USD": raw}) == DEFAULT_DAILY_CAP_USD


def test_the_reason_names_the_day_and_the_amounts() -> None:
    assert daily_cap_reached(0.5, 1.0) is None
    reason = daily_cap_reached(1.0, 1.0)
    assert reason is not None
    assert "daily cost cap reached" in reason and "1.0000 / 1.0000" in reason
    assert "not reviewed by the model" in reason


def test_spend_of_any_lab_today_stops_the_model_and_leaves_the_constraint_unsure(
    database: dict[str, object], db: Db
) -> None:
    other_lab = seed(db)
    db.execute("update check_jobs set finished_at = now() where submission_id = %s", (other_lab,))
    spend(db, other_lab, 1, 1.0)
    submission = seed(db)
    client = RecordingClient(violation_answer())

    assert run(database, client, cap=1.0) == "completed"

    assert client.prompts == []
    c1, c2 = findings(db, submission)
    assert c1[1:3] == ("violation", "hard_rule")  # the ban list needs no model
    assert c2[1:3] == ("unsure", "guardrail")
    assert c2[5] == "cost_cap"
    assert "daily cost cap reached" in str(c2[4]) and "1.0000 / 1.0000" in str(c2[4])
    assert c2[6] is None


def test_below_the_daily_cap_the_model_is_called(database: dict[str, object], db: Db) -> None:
    other_lab = seed(db)
    db.execute("update check_jobs set finished_at = now() where submission_id = %s", (other_lab,))
    spend(db, other_lab, 1, 0.9)
    submission = seed(db)
    client = RecordingClient(violation_answer())
    run(database, client, cap=1.0)
    assert len(client.prompts) == 1
    assert findings(db, submission)[1][1:3] == ("violation", "model")


def test_yesterdays_spend_does_not_count(database: dict[str, object], db: Db) -> None:
    other_lab = seed(db)
    db.execute("update check_jobs set finished_at = now() where submission_id = %s", (other_lab,))
    spend(db, other_lab, 1, 5.0)
    db.execute("update checker_model_attempts set occurred_at = now() - interval '2 days'")
    submission = seed(db)
    client = RecordingClient(violation_answer())
    run(database, client, cap=1.0)
    assert len(client.prompts) == 1
    assert findings(db, submission)[1][1:3] == ("violation", "model")


def test_an_attempt_without_a_price_counts_as_the_estimate(
    database: dict[str, object], db: Db
) -> None:
    submission = seed(db)
    spend(db, other_submission(db, submission), 100, None)  # 100 x 0.0005 = 0.05
    client = RecordingClient(violation_answer())
    run(database, client, cap=0.05)
    assert client.prompts == []
    assert findings(db, submission)[1][5] == "cost_cap"


def test_the_lab_cap_still_applies_first(database: dict[str, object], db: Db) -> None:
    submission = seed(db)
    spend(db, other_submission(db, submission), 1, 0.05)  # the floor of the lab cap
    client = RecordingClient(violation_answer())
    run(database, client, cap=100.0)
    assert client.prompts == []
    assert "lab cost cap reached" in str(findings(db, submission)[1][4])


def test_without_a_daily_cap_nothing_changes(database: dict[str, object], db: Db) -> None:
    other_lab = seed(db)
    db.execute("update check_jobs set finished_at = now() where submission_id = %s", (other_lab,))
    spend(db, other_lab, 1, 50.0)
    submission = seed(db)
    client = RecordingClient(violation_answer())
    run(database, client, cap=None)
    assert len(client.prompts) == 1
    assert findings(db, submission)[1][1:3] == ("violation", "model")


def test_the_worker_process_reads_the_cap_from_the_environment(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    seen: list[float | None] = []

    class Recorder:
        def __init__(
            self, conninfo: object, judge: object, *, lease: timedelta, **kw: float
        ) -> None:
            seen.append(kw.get("daily_cap_usd"))

        def run_once(self) -> str:
            return "idle"

    monkeypatch.setattr(worker_module, "CheckWorker", Recorder)
    monkeypatch.setattr(worker_module, "conninfo_from_env", lambda: {})
    monkeypatch.setattr(
        worker_module,
        "semantic_judge",
        lambda args: object() if isinstance(args, argparse.Namespace) else None,
    )
    monkeypatch.setenv("CHECKER_DAILY_COST_CAP_USD", "0.4")
    assert worker_module.main(["--once"]) == 0
    monkeypatch.delenv("CHECKER_DAILY_COST_CAP_USD")
    assert worker_module.main(["--once"]) == 0
    assert seen == [0.4, DEFAULT_DAILY_CAP_USD]
