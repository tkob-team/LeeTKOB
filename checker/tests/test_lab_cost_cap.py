# ruff: noqa: F811, F401
"""T135: a TA's own cap (labs.cost_cap_usd) replaces the formula for that lab only."""

import uuid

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
    worker,
)

from checker.cost_cap import lab_cost_cap_usd
from checker.model_judge import GeminiJudge
from checker.operations import Monitor
from checker.worker import CheckWorker

Db = psycopg.Connection[tuple[object, ...]]


def set_cap(db: Db, submission: uuid.UUID, cap: str | None) -> None:
    db.execute(
        """
        update labs set cost_cap_usd = %s::numeric
        where id = (select lab_id from submissions where id = %s)
        """,
        (cap, submission),
    )


def capped_lab(db: Db, cap: str | None, spent: float | None = None) -> uuid.UUID:
    """A lab with one waiting submission, and ``spent`` USD already used by another one."""
    submission = seed(db)
    set_cap(db, submission, cap)
    if spent is not None:
        spend(db, other_submission(db, submission), 1, spent)
    return submission


def max_cap_ratio(database: dict[str, object]) -> float | None:
    monitor = Monitor(database)
    monitor.sample()
    assert monitor.metrics is not None
    return monitor.metrics["model_max_lab_cap_ratio"]


def test_the_override_replaces_the_formula_and_its_floor() -> None:
    assert lab_cost_cap_usd(60, 4, 0.01) == 0.01
    assert lab_cost_cap_usd(0, 0, 0.0) == 0.0
    assert lab_cost_cap_usd(1, 1, 10.0) == 10.0


def test_a_lab_at_its_own_low_cap_is_unsure_without_a_model_call(
    database: dict[str, object], db: Db
) -> None:
    submission = capped_lab(db, "0.01", spent=0.01)  # below the floor of the formula, 0.05
    client = RecordingClient(violation_answer())

    assert worker(database, client).run_once() == "completed"

    assert client.prompts == []
    c1, c2 = findings(db, submission)
    assert c1[1:3] == ("violation", "hard_rule")
    assert c2[1:3] == ("unsure", "guardrail")
    assert c2[5] == "cost_cap"
    assert "0.0100 / 0.0100" in str(c2[4])
    assert c2[6] is None


def test_a_low_cap_does_not_touch_another_lab(database: dict[str, object], db: Db) -> None:
    capped = capped_lab(db, "0.01", spent=0.01)
    other = capped_lab(db, None, spent=0.01)
    client = RecordingClient(violation_answer())
    grader = worker(database, client)

    assert [grader.run_once(), grader.run_once()] == ["completed", "completed"]

    assert len(client.prompts) == 1
    assert findings(db, capped)[1][5] == "cost_cap"
    assert findings(db, other)[1][1:3] == ("violation", "model")


def test_a_cap_above_the_floor_lets_the_lab_spend_more(database: dict[str, object], db: Db) -> None:
    submission = capped_lab(db, "0.2", spent=0.06)
    client = RecordingClient(violation_answer())
    worker(database, client).run_once()
    assert len(client.prompts) == 1
    assert findings(db, submission)[1][1:3] == ("violation", "model")


@pytest.mark.parametrize(("spent", "calls"), [(0.049, 1), (0.05, 0)])
def test_without_a_cap_the_formula_still_decides(
    database: dict[str, object], db: Db, spent: float, calls: int
) -> None:
    capped_lab(db, None, spent=spent)
    client = RecordingClient(violation_answer())
    worker(database, client).run_once()
    assert len(client.prompts) == calls


def test_cap_zero_never_calls_the_model_and_hard_rules_still_decide(
    database: dict[str, object], db: Db
) -> None:
    submission = capped_lab(db, "0")
    client = RecordingClient(violation_answer())

    assert worker(database, client).run_once() == "completed"

    assert client.prompts == [] and client.verifications == []
    c1, c2 = findings(db, submission)
    assert c1[1:3] == ("violation", "hard_rule")
    assert (c2[1], c2[5]) == ("unsure", "cost_cap")
    assert db.execute("select count(*) from checker_model_attempts").fetchone() == (0,)


def test_the_dashboard_measures_spend_against_the_labs_own_cap(
    database: dict[str, object], db: Db
) -> None:
    submission = capped_lab(db, None, spent=0.01)
    assert max_cap_ratio(database) == pytest.approx(0.2)  # 0.01 / 0.05
    set_cap(db, submission, "0.02")
    assert max_cap_ratio(database) == pytest.approx(0.5)


def test_cap_zero_does_not_break_the_dashboard_or_hide_other_labs(
    database: dict[str, object], db: Db
) -> None:
    capped_lab(db, "0", spent=0.01)
    assert max_cap_ratio(database) is None
    capped_lab(db, None, spent=0.01)
    assert max_cap_ratio(database) == pytest.approx(0.2)


def test_the_daily_cap_still_stops_a_lab_with_a_higher_cap_of_its_own(
    database: dict[str, object], db: Db
) -> None:
    submission = capped_lab(db, "10", spent=0.5)
    client = RecordingClient(violation_answer())
    judge = GeminiJudge(client, ["fake-model"], rpm=0)
    CheckWorker(database, judge, lease=LEASE, daily_cap_usd=0.5).run_once()
    assert client.prompts == []
    assert "daily cost cap reached" in str(findings(db, submission)[1][4])
