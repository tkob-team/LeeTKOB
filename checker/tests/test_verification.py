"""T134: a model violation is confirmed by a second call before it can reach the TA.

Fake model, no network. A confirmed violation keeps the first call's evidence; anything else
(rejected, bad schema, timeout, cost cap, deadline) is unsure with cause model.
"""

import json
from pathlib import Path

import pytest

from checker import cli
from checker.model_judge import VERIFICATION_MARKER, GeminiJudge, ModelReply, RateLimited
from checker.semantic import Judgement, SemanticCase
from checker.trace import trace_submission

SOURCE = """#include <cstdio>
// written by 23127042
int total(int n) {
    int s = 0;
    for (int i = 1; i <= n; ++i) s += i;
    return s;
}
int main() { std::printf("%d\\n", total(5)); }
"""
LOOP: dict[str, object] = {"line": 5, "text": "for (int i = 1; i <= n; ++i) s += i;"}
LOOP_TEXT = "for (int i = 1; i <= n; ++i) s += i;"
FIRST_REASON = "adds the numbers with a loop"
VIOLATION = json.dumps({"verdict": "violation", "evidence": [LOOP], "reason": FIRST_REASON})
PASS = json.dumps({"verdict": "pass", "evidence": [], "reason": "recursive"})
UNSURE = json.dumps({"verdict": "unsure", "evidence": [], "reason": "cannot tell"})
CONFIRMED = json.dumps({"confirmed": True, "reason": "the loop is not recursion"})
DENIED = json.dumps({"confirmed": False, "reason": "the line alone does not break the rule"})


def case(**extra: object) -> SemanticCase:
    return SemanticCase(
        "Print 1 + ... + n.",
        "C2",
        "Use recursion you wrote yourself.",
        SOURCE,
        **extra,  # type: ignore[arg-type]
    )


class Script:
    """Answers the first call and the verification call separately; records every prompt."""

    def __init__(self, first: str, second: str | Exception = CONFIRMED) -> None:
        self.first = first
        self.second = second
        self.prompts: list[str] = []
        self.on_call: list[object] = []

    def generate(self, model: str, prompt: str, timeout_s: float) -> ModelReply:
        self.prompts.append(prompt)
        for hook in self.on_call:
            assert callable(hook)
            hook()
        if VERIFICATION_MARKER in prompt:
            if isinstance(self.second, Exception):
                raise self.second
            return ModelReply(self.second, "resp-v", "fake-001", 30, 7)
        return ModelReply(self.first, "resp-1", "fake-001", 20, 5)


def judge_with(script: Script, **kw: object) -> GeminiJudge:
    return GeminiJudge(script, ["fake-model"], rpm=0, **kw)  # type: ignore[arg-type]


def assert_not_confirmed(outcome: Judgement) -> None:
    assert outcome.result.verdict == "unsure"
    assert outcome.result.evidence == ()
    assert outcome.result.unsure_cause == "model"
    assert outcome.call["unsure_cause"] == "model"
    assert "violation not confirmed" in outcome.result.reason


def test_a_confirmed_violation_keeps_the_evidence_and_has_its_own_record() -> None:
    script = Script(VIOLATION)
    outcome = judge_with(script, prices={"fake-model": (1.0, 2.0)}).judge(case())

    assert len(script.prompts) == 2
    assert outcome.result.verdict == "violation"
    # The original line, indentation kept.
    assert [(e.line, e.text) for e in outcome.result.evidence] == [(5, "    " + LOOP_TEXT)]
    assert outcome.result.reason == FIRST_REASON
    # The main record describes the first call only.
    assert outcome.call["attempts"] == 1
    assert outcome.call["input_tokens"] == 20
    assert outcome.call["output_tokens"] == 5
    assert outcome.call["cost_usd"] == pytest.approx((20 * 1.0 + 5 * 2.0) / 1e6)
    assert outcome.call["provider_request_id"] == "resp-1"
    assert outcome.call["outcome"] == "ok"
    record = outcome.call["verification"]
    assert isinstance(record, dict)
    assert record["confirmed"] is True and record["outcome"] == "ok"
    assert record["attempts"] == 1
    assert record["input_tokens"] == 30 and record["output_tokens"] == 7
    assert record["cost_usd"] == pytest.approx((30 * 1.0 + 7 * 2.0) / 1e6)
    assert record["provider_request_id"] == "resp-v"
    assert "latency_ms" in record and record["model"] == "fake-model"


def test_the_verification_prompt_has_one_constraint_the_evidence_and_the_first_reason() -> None:
    script = Script(VIOLATION)
    judge_with(script).judge(case())
    first, second = script.prompts

    assert VERIFICATION_MARKER not in first
    assert second.startswith(VERIFICATION_MARKER)
    assert "Print 1 + ... + n." in second
    assert second.count("Use recursion you wrote yourself.") == 1
    assert "   5|     " + LOOP_TEXT in second  # numbered, comment-free code
    assert LOOP_TEXT in second and "line 5" in second
    assert FIRST_REASON in second
    assert "checked separately" in second
    assert "23127042" not in second and "written by" not in second


def test_a_rejected_violation_is_unsure_model() -> None:
    script = Script(VIOLATION, DENIED)
    outcome = judge_with(script).judge(case())
    assert len(script.prompts) == 2
    assert_not_confirmed(outcome)
    record = outcome.call["verification"]
    assert isinstance(record, dict) and record["confirmed"] is False
    assert record["outcome"] == "ok" and outcome.call["attempts"] == 1


@pytest.mark.parametrize(
    "bad",
    [
        "not json",
        "```json\n" + CONFIRMED + "\n```",
        "Sure. " + CONFIRMED,
        json.dumps({"confirmed": "yes", "reason": "r"}),
        json.dumps({"confirmed": True}),
        json.dumps({"reason": "r"}),
        json.dumps({"confirmed": True, "reason": "r", "extra": 1}),
        json.dumps({"confirmed": True, "reason": "r", "deduction": 3}),
        '{"confirmed": false, "reason": "r", "confirmed": true}',
        '{"confirmed": true, "reason": "r", "reason": "s"}',
        "",
    ],
)
def test_a_verification_answer_outside_the_schema_is_unsure_model(bad: str) -> None:
    outcome = judge_with(Script(VIOLATION, bad)).judge(case())
    assert_not_confirmed(outcome)


def test_a_verification_timeout_is_unsure_model() -> None:
    outcome = judge_with(Script(VIOLATION, TimeoutError("slow"))).judge(case())
    assert_not_confirmed(outcome)


def test_a_failed_verification_call_is_unsure_model() -> None:
    outcome = judge_with(Script(VIOLATION, RuntimeError("boom"))).judge(case())
    assert_not_confirmed(outcome)


def test_a_rate_limited_verification_is_retried_then_unsure_model() -> None:
    script = Script(VIOLATION, RateLimited("429"))
    outcome = judge_with(script, sleep=lambda s: None).judge(case())
    assert len(script.prompts) == 1 + 4  # the first call, then the verification and 3 retries
    assert_not_confirmed(outcome)
    record = outcome.call["verification"]
    assert isinstance(record, dict) and record["attempts"] == 4
    assert outcome.call["attempts"] == 1


class OneCallGate:
    def __init__(self) -> None:
        self.recorded: list[float | None] = []

    def exhausted(self) -> str | None:
        return "lab cost cap reached: fake" if self.recorded else None

    def record(self, cost_usd: float | None) -> None:
        self.recorded.append(cost_usd)


def test_the_verification_call_counts_against_the_cost_cap() -> None:
    gate = OneCallGate()
    script = Script(VIOLATION)
    outcome = judge_with(script).judge(case(gate=gate))
    assert len(script.prompts) == 1  # the cap was reached after the first call
    assert_not_confirmed(outcome)
    assert "cost cap" in outcome.result.reason


class AllowTwo:
    def __init__(self) -> None:
        self.recorded: list[float | None] = []

    def exhausted(self) -> str | None:
        return None

    def record(self, cost_usd: float | None) -> None:
        self.recorded.append(cost_usd)


def test_both_calls_are_recorded_with_the_gate() -> None:
    gate = AllowTwo()
    judge_with(Script(VIOLATION)).judge(case(gate=gate))
    assert len(gate.recorded) == 2


def test_no_verification_call_starts_after_the_deadline() -> None:
    now = [0.0]
    script = Script(VIOLATION)
    script.on_call.append(lambda: now.__setitem__(0, now[0] + 2.0))  # each call takes 2 s
    judge = judge_with(script, clock=lambda: now[0])
    outcome = judge.judge(case(ends_at=1.0))
    assert len(script.prompts) == 1
    assert_not_confirmed(outcome)
    assert "deadline" in outcome.result.reason


@pytest.mark.parametrize("first", [PASS, UNSURE])
def test_pass_and_unsure_are_not_verified(first: str) -> None:
    script = Script(first)
    outcome = judge_with(script).judge(case())
    assert len(script.prompts) == 1
    assert outcome.result.verdict in {"pass", "unsure"}
    assert "verification" not in outcome.call


def test_a_violation_whose_evidence_does_not_match_is_not_verified() -> None:
    wrong = json.dumps(
        {"verdict": "violation", "evidence": [{"line": 5, "text": "invented"}], "reason": "r"}
    )
    script = Script(wrong)
    outcome = judge_with(script).judge(case())
    assert len(script.prompts) == 1
    assert outcome.result.unsure_cause == "evidence"


def test_the_call_log_shows_both_calls(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    root = tmp_path
    (root / "problems" / "p").mkdir(parents=True)
    (root / "problems" / "p" / "statement.md").write_text("Sum.\n", "utf-8")
    (root / "problems" / "p" / "constraints.json").write_text(
        json.dumps([{"id": "C1", "text": "Use recursion you wrote yourself."}])
    )
    (root / "solutions" / "p").mkdir(parents=True)
    (root / "solutions" / "p" / "s1.cpp").write_text(SOURCE, "utf-8")
    script = Script(VIOLATION)
    monkeypatch.setattr(cli, "semantic_judge", lambda args: judge_with(script))
    out, log = root / "p.jsonl", root / "calls.jsonl"
    assert cli.main(["--data", str(root), "--out", str(out), "--call-log", str(log)]) == 0

    entry = json.loads(log.read_text("utf-8").splitlines()[0])
    assert entry["verdict"] == "violation"
    assert entry["attempts"] == 1 and entry["verification"]["confirmed"] is True


def test_each_call_is_reported_as_its_own_model_attempt() -> None:
    """The worker stores one checker_model_attempts row per event, so the cap sees both calls."""
    seen: list[dict[str, object]] = []
    with trace_submission("sub-1", seen.append):
        judge_with(Script(VIOLATION), prices={"fake-model": (1.0, 2.0)}).judge(case())

    assert [e["attempt"] for e in seen] == [1, 1]
    assert seen[0]["model_call_id"] != seen[1]["model_call_id"]
    assert [e["outcome"] for e in seen] == ["answered", "answered"]
    assert seen[0]["cost_usd"] == pytest.approx((20 * 1.0 + 5 * 2.0) / 1e6)
    assert seen[1]["cost_usd"] == pytest.approx((30 * 1.0 + 7 * 2.0) / 1e6)


def test_the_verification_call_is_paced_like_the_first_call() -> None:
    """15 requests per minute: the two calls of one violation start 4 s apart, and the next
    pair's first call another 4 s later."""
    now = [0.0]
    sleeps: list[float] = []

    def sleep(seconds: float) -> None:
        sleeps.append(seconds)
        now[0] += seconds

    judge = GeminiJudge(
        Script(VIOLATION), ["fake-model"], rpm=15, sleep=sleep, clock=lambda: now[0]
    )
    judge.judge(case())  # first call, then the verification
    judge.judge(case())  # the next pair
    assert sleeps == [4.0, 4.0, 4.0]


def test_the_verification_prompt_judges_the_whole_constraint_not_one_line() -> None:
    """Rejections in the T134 dev runs came from two misreadings, which the prompt now closes."""
    script = Script(VIOLATION)
    judge_with(script).judge(case())
    rules = script.prompts[1].split("<statement>")[0]

    # Both questions are asked: does the code break this constraint, and do the lines belong.
    assert "whether the code breaks exactly this constraint" in rules
    assert "belong to that place" in rules
    # An algorithm or structure constraint is broken by the code as a whole.
    assert "no single line has to break" in rules
    assert "whole constraint" in rules
    # Other constraints are checked separately, but failing to do what this one requires counts
    # even when the same code could also break another rule.
    assert "checked separately" in rules
    assert "even if the same code could also break another rule" in rules
    # Not sure still means false.
    assert "cannot tell" in rules


def test_the_verification_prompt_checks_the_first_reason_against_the_constraint_text() -> None:
    """The first reason can add a requirement the constraint does not state; the verifier must
    not repeat it."""
    script = Script(VIOLATION)
    judge_with(script).judge(case())
    rules = script.prompts[1].split("<statement>")[0]

    assert "a claim to check" in rules
    assert "not in the constraint text" in rules
    assert "answer false" in rules
