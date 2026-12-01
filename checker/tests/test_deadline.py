"""--deadline: a run that would outlast the marking container still writes every pair.

Pairs whose model call has not started when the deadline passes become unsure (cause timeout)
without a call; the file keeps one line per pair and the command exits 0.
"""

import json
import threading
import time
from pathlib import Path
from types import SimpleNamespace

import pytest

from checker import cli
from checker.hard_rules import RuleResult
from checker.semantic import Judgement, SemanticCase

EVAL = Path(__file__).resolve().parents[2] / "eval"


class FakeClock:
    """Time that moves only when a fake model call takes time, never with the machine's speed."""

    def __init__(self) -> None:
        self.now = 0.0

    def monotonic(self) -> float:
        return self.now


class SlowJudge:
    """Answers pass after a fixed delay; counts the calls it received.

    With a FakeClock the delay advances that clock instead of sleeping.
    """

    def __init__(self, delay_s: float, clock: FakeClock | None = None) -> None:
        self.delay_s = delay_s
        self.clock = clock
        self.calls = 0
        self._lock = threading.Lock()

    def judge(self, case: SemanticCase) -> Judgement:
        with self._lock:
            self.calls += 1
            if self.clock is not None:
                self.clock.now += self.delay_s
        if self.clock is None:
            time.sleep(self.delay_s)
        return Judgement(
            RuleResult("pass", (), "slow fake"), {"called": True, "decided_by": "model"}
        )


def read_jsonl(path: Path) -> list[dict[str, object]]:
    return [json.loads(line) for line in path.read_text("utf-8").splitlines()]


def test_default_deadline_is_1200_seconds() -> None:
    args = cli.parse_args(["--data", "x", "--out", "y"])
    assert args.deadline == 1200


def test_deadline_must_be_positive() -> None:
    with pytest.raises(SystemExit) as exit_info:
        cli.parse_args(["--data", "x", "--out", "y", "--deadline", "0"])
    assert exit_info.value.code == 2


def test_pairs_after_the_deadline_are_unsure_and_logged(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    clock = FakeClock()
    judge = SlowJudge(delay_s=0.2, clock=clock)
    monkeypatch.setattr(cli, "semantic_judge", lambda args: judge)
    monkeypatch.setattr(cli, "time", SimpleNamespace(monotonic=clock.monotonic))
    out, log = tmp_path / "p.jsonl", tmp_path / "calls.jsonl"
    argv = ["--data", str(EVAL / "dev"), "--out", str(out), "--call-log", str(log)]

    assert cli.main([*argv, "--deadline", "0.5"]) == 0
    # 0.2 s per call on the fake clock: calls start at 0.0, 0.2 and 0.4; the rest are cut.
    assert judge.calls == 3

    predictions = read_jsonl(out)
    calls = read_jsonl(log)
    full = tmp_path / "full.jsonl"
    monkeypatch.setattr(cli, "semantic_judge", lambda args: SlowJudge(delay_s=0))
    cli.main(["--data", str(EVAL / "dev"), "--out", str(full)])
    every_pair = [(r["solution"], r["constraint"]) for r in read_jsonl(full)]
    assert [(r["solution"], r["constraint"]) for r in predictions] == every_pair
    assert [(c["solution"], c["constraint"]) for c in calls] == every_pair

    cut = [c for c in calls if c["decided_by"] == "deadline"]
    called = [c for c in calls if c["called"]]
    assert 1 <= judge.calls == len(called)
    assert cut, "a 0.5 s deadline with 0.2 s calls must cut some semantic pairs"
    for entry in cut:
        assert entry["called"] is False
        assert entry["verdict"] == "unsure"
        assert entry["unsure_cause"] == "timeout"
        assert "deadline" in str(entry["reason"])
    cut_keys = {(c["solution"], c["constraint"]) for c in cut}
    for row in predictions:
        if (row["solution"], row["constraint"]) in cut_keys:
            assert row["verdict"] == "unsure" and row["evidence"] == []


def test_hard_rule_pairs_are_still_decided_after_the_deadline(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    argv = ["--data", str(EVAL / "dev"), "--out", str(tmp_path / "p.jsonl")]
    monkeypatch.setattr(cli, "semantic_judge", lambda args: SlowJudge(delay_s=0))
    cli.main([*argv, "--call-log", str(tmp_path / "full.jsonl")])
    monkeypatch.setattr(cli, "semantic_judge", lambda args: SlowJudge(delay_s=0.2))
    cli.main([*argv, "--call-log", str(tmp_path / "cut.jsonl"), "--deadline", "0.1"])

    def hard(name: str) -> list[dict[str, object]]:
        return [c for c in read_jsonl(tmp_path / name) if c["decided_by"] == "hard_rule"]

    assert hard("full.jsonl")
    assert hard("cut.jsonl") == hard("full.jsonl")
