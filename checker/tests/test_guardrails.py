"""Guardrails G1-G5 of the semantic judge, each named in its test (fake model, no network).

docs/pa4/guardrail-tests.md lists, for every guardrail, the function that implements it and
the tests that fail when it is removed. Every case here uses generic code written for these
tests, never a solution from eval/dev.
"""

import json

import pytest

from checker.model_judge import GeminiJudge, ModelReply
from checker.semantic import Judgement, SemanticCase

SOURCE = """#include <cstdio>
int total(int n) {
    int s = 0;
    for (int i = 1; i <= n; ++i) s += i;
    return s;
}
int main() { std::printf("%d\\n", total(5)); }
"""
CASE = SemanticCase("Print 1 + ... + n.", "C2", "Use recursion you wrote yourself.", SOURCE)
LOOP = {"line": 4, "text": "for (int i = 1; i <= n; ++i) s += i;"}


class ScriptedClient:
    def __init__(self, text: str) -> None:
        self.text = text
        self.prompts: list[str] = []

    def generate(self, model: str, prompt: str, timeout_s: float) -> ModelReply:
        self.prompts.append(prompt)
        return ModelReply(self.text, "resp-g", "fake-001", 10, 5)


def judge(text: str, case: SemanticCase = CASE) -> tuple[Judgement, ScriptedClient]:
    client = ScriptedClient(text)
    return GeminiJudge(client, ["fake-model"], rpm=0).judge(case), client


def answer(verdict: str, evidence: list[dict[str, object]], reason: str = "r") -> str:
    return json.dumps({"verdict": verdict, "evidence": evidence, "reason": reason})


def assert_unsure(outcome: Judgement, cause: str) -> None:
    assert outcome.result.verdict == "unsure"
    assert outcome.result.evidence == ()
    assert outcome.result.unsure_cause == cause


# --- G1: only JSON that matches the schema exactly is read --------------------------------

VIOLATION = answer("violation", [LOOP])
PASS = answer("pass", [])


@pytest.mark.parametrize(
    "text",
    [
        "```json\n" + VIOLATION + "\n```",
        "```\n" + PASS + "\n```",
        "Here is my review of the constraint.\n\n" + VIOLATION,
        "The code passes. " + PASS,
        PASS + "\nThe loop on line 4 is fine.",
    ],
    ids=["fenced-violation", "fenced-pass", "prose-violation", "prose-pass", "trailing-prose"],
)
def test_G1_json_wrapped_in_a_fence_or_prose_is_unsure_schema(text: str) -> None:
    outcome, _ = judge(text)
    assert_unsure(outcome, "schema")


@pytest.mark.parametrize(
    "text",
    [
        '{"verdict": "violation", "evidence": [{"line": 4, "text": '
        '"for (int i = 1; i <= n; ++i) s += i;"}], "reason": "r", "verdict": "pass"}',
        '{"verdict": "pass", "evidence": [{"line": 4, "text": '
        '"for (int i = 1; i <= n; ++i) s += i;"}], "reason": "r", "verdict": "violation"}',
        '{"verdict": "pass", "evidence": [], "reason": "r", "reason": "second"}',
        '{"verdict": "violation", "evidence": [{"line": 4, "line": 5, "text": '
        '"for (int i = 1; i <= n; ++i) s += i;"}], "reason": "r"}',
    ],
    ids=["violation-then-pass", "pass-then-violation", "reason-twice", "nested-line-twice"],
)
def test_G1_duplicate_keys_are_unsure_schema(text: str) -> None:
    outcome, _ = judge(text)
    assert_unsure(outcome, "schema")


def test_G1_exact_schema_answer_is_read() -> None:
    outcome, _ = judge(VIOLATION)
    assert outcome.result.verdict == "violation"
    assert [e.line for e in outcome.result.evidence] == [4]
