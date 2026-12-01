"""G4, cost cap per lab: once the cap is reached no model call starts and the rest is unsure.

Judge and CLI parts use a fake model client; the worker part is in test_worker.py (database).
"""

import json
from pathlib import Path

import pytest
from checker.cost_cap import CALL_ESTIMATE_USD, MemoryGate, lab_cost_cap_usd

from checker import cli
from checker.model_judge import GeminiJudge, ModelReply, RateLimited
from checker.semantic import SemanticCase

PASS = json.dumps({"verdict": "pass", "evidence": [], "reason": "ok"})
SOURCE = "int main() { return 0; }\n"


class ScriptedClient:
    def __init__(self, script: list[ModelReply | Exception]) -> None:
        self.script = list(script)
        self.calls = 0

    def generate(self, model: str, prompt: str, timeout_s: float) -> ModelReply:
        self.calls += 1
        step = self.script.pop(0) if self.script else ModelReply(PASS, "r", "v", 10, 5)
        if isinstance(step, Exception):
            raise step
        return step


class StopAfter:
    """A gate that allows ``allowed`` call starts, then reports the cap."""

    def __init__(self, allowed: int) -> None:
        self.allowed = allowed
        self.recorded: list[float | None] = []

    def exhausted(self) -> str | None:
        if len(self.recorded) < self.allowed:
            return None
        return "cost cap reached (fake)"

    def record(self, cost_usd: float | None) -> None:
        self.recorded.append(cost_usd)


def case(gate: object | None) -> SemanticCase:
    return SemanticCase("Print nothing.", "C1", "Use recursion.", SOURCE, gate=gate)  # type: ignore[arg-type]


def test_cap_is_two_calls_per_student_and_constraint_with_a_floor() -> None:
    assert CALL_ESTIMATE_USD == 0.0005
    assert lab_cost_cap_usd(students=0, constraints=0) == 0.05
    assert lab_cost_cap_usd(students=10, constraints=3) == 0.05  # 0.03 is below the floor
    assert lab_cost_cap_usd(students=60, constraints=4) == pytest.approx(0.24)


def test_memory_gate_counts_a_call_without_a_price_as_the_estimate() -> None:
    gate = MemoryGate(cap_usd=0.0012)
    assert gate.exhausted() is None
    gate.record(None)
    gate.record(0.0004)
    assert gate.exhausted() is None  # 0.0009
    gate.record(None)
    reason = gate.exhausted()
    assert reason is not None
    assert "0.0014 / 0.0012" in reason


def test_judge_at_the_cap_does_not_call_the_model() -> None:
    client = ScriptedClient([])
    outcome = GeminiJudge(client, ["m"], rpm=0).judge(case(StopAfter(0)))
    assert client.calls == 0
    assert outcome.result.verdict == "unsure"
    assert outcome.result.unsure_cause == "cost_cap"
    assert outcome.result.reason == "cost cap reached (fake)"
    assert outcome.call["called"] is False
    assert outcome.call["unsure_cause"] == "cost_cap"


def test_judge_below_the_cap_calls_and_records_the_cost() -> None:
    gate = StopAfter(1)
    client = ScriptedClient([ModelReply(PASS, "r", "v", 10, 5)])
    outcome = GeminiJudge(client, ["m"], rpm=0, prices={"m": (1.0, 2.0)}).judge(case(gate))
    assert outcome.result.verdict == "pass"
    assert gate.recorded == [pytest.approx(20e-6)]


def test_cap_is_checked_before_every_retry() -> None:
    gate = StopAfter(1)
    client = ScriptedClient([RateLimited("429"), ModelReply(PASS, "r", "v", 10, 5)])
    outcome = GeminiJudge(client, ["m"], rpm=0, sleep=lambda s: None).judge(case(gate))
    assert client.calls == 1  # the retry never started
    assert gate.recorded == [None]  # a call without a price is recorded as such
    assert outcome.result.verdict == "unsure"
    assert outcome.result.unsure_cause == "cost_cap"
    assert outcome.call["attempts"] == 1


def test_cap_is_checked_before_a_fallback_model() -> None:
    gate = StopAfter(1)
    client = ScriptedClient([RateLimited("quota", daily=True)])
    outcome = GeminiJudge(client, ["a", "b"], rpm=0).judge(case(gate))
    assert client.calls == 1
    assert outcome.result.unsure_cause == "cost_cap"


def dataset(root: Path) -> Path:
    for problem in ("p1", "p2"):
        (root / "problems" / problem).mkdir(parents=True)
        (root / "problems" / problem / "statement.md").write_text("Do it.\n", "utf-8")
        constraints = [{"id": f"C{i}", "text": f"Semantic rule {i}."} for i in range(1, 5)]
        (root / "problems" / problem / "constraints.json").write_text(json.dumps(constraints))
        (root / "solutions" / problem).mkdir(parents=True)
        (root / "solutions" / problem / "s1.cpp").write_text(SOURCE, "utf-8")
    return root


def run_cli(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path, client: ScriptedClient
) -> list[dict[str, object]]:
    monkeypatch.setattr(
        cli, "semantic_judge", lambda args: GeminiJudge(client, ["unpriced"], rpm=0)
    )
    out, log = tmp_path / "p.jsonl", tmp_path / "calls.jsonl"
    data = dataset(tmp_path / "data")
    assert cli.main(["--data", str(data), "--out", str(out), "--call-log", str(log)]) == 0
    return [json.loads(line) for line in log.read_text("utf-8").splitlines()]


def test_cli_cap_is_per_problem_and_comes_from_the_environment(
    monkeypatch: pytest.MonkeyPatch, tmp_path: Path
) -> None:
    monkeypatch.setenv("CHECK_COST_CAP_USD", "0.001")  # two unpriced calls per problem
    client = ScriptedClient([])
    calls = run_cli(monkeypatch, tmp_path, client)

    assert client.calls == 4
    for problem in ("p1", "p2"):
        mine = [c for c in calls if c["solution"] == f"{problem}/s1"]
        assert [c["verdict"] for c in mine] == ["pass", "pass", "unsure", "unsure"]
        for capped in mine[2:]:
            assert capped["called"] is False
            assert capped["unsure_cause"] == "cost_cap"
            assert "0.0010 / 0.0010" in str(capped["reason"])


def test_cli_default_cap_is_015_usd(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    monkeypatch.delenv("CHECK_COST_CAP_USD", raising=False)
    client = ScriptedClient([ModelReply(PASS, "r", "v", 10, 5) for _ in range(8)])
    calls = run_cli(monkeypatch, tmp_path, client)
    assert client.calls == 8
    assert all(c["verdict"] == "pass" for c in calls)
    assert cli.cost_cap_from_env() == 0.15
