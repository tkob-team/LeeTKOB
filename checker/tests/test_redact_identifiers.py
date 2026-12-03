"""Student IDs inside identifiers are masked before the model sees the code (T130).

Fake model client only: no network. A masked name gets a stable placeholder (``id_m1``,
``id_m2`` ...); the answer is mapped back before it is checked or shown to anyone.
"""

import re

from test_model_judge import CONSTRAINT, STATEMENT, FakeClient, judge_with, reply

from checker.hard_rules import check
from checker.redact import redact, sanitize
from checker.semantic import SemanticCase

SOURCE = """#include <cstdio>
#define MAX_23120255 3
typedef int T23120255;
int sv_23120255(int* a, int n) { return n == 0 ? 0 : a[0] + sv_23120255(a + 1, n - 1); }
int main() {
    T23120255 s23120255x = 23120255;
    int other_22120345 = 2, long_123456789 = 1;
    for (int i = 0; i < MAX_23120255; i++) s23120255x += i;
    std::printf("%d %d\\n", sv_23120255(&s23120255x, 1), other_22120345);
}
"""
PLACEHOLDER = re.compile(r"\bid_m\d+\b")
CASE = SemanticCase(STATEMENT, "C2", CONSTRAINT, SOURCE)


def test_identifiers_with_an_id_get_consistent_placeholders() -> None:
    clean = redact(SOURCE).text
    for name in ("sv_23120255", "s23120255x", "MAX_23120255", "T23120255", "other_22120345"):
        assert name not in clean
    assert "= 23120255;" in clean  # the constant stays
    table = redact(SOURCE).mapping
    assert set(table.values()) == {
        "sv_23120255",
        "s23120255x",
        "MAX_23120255",
        "T23120255",
        "other_22120345",
    }
    assert len(table) == 5  # different names, different placeholders
    inverse = {original: placeholder for placeholder, original in table.items()}
    # same name -> same placeholder, at every use
    assert clean.count(inverse["sv_23120255"]) == 3
    assert clean.count(inverse["s23120255x"]) == 3
    assert clean.count(inverse["MAX_23120255"]) == 2
    assert all(PLACEHOLDER.fullmatch(p) for p in table)
    assert "id_m1" in table


def test_line_numbers_are_kept() -> None:
    clean = redact(SOURCE).text
    assert clean.count("\n") == SOURCE.count("\n")
    assert clean.split("\n")[3].startswith("int ")


def test_run_inside_a_longer_digit_string_is_not_an_id() -> None:
    clean = redact(SOURCE).text
    assert "long_123456789" in clean


def test_numeric_constants_are_not_masked() -> None:
    clean = redact("int x = 23120255;\nint main() { return x; }\n").text
    assert "int x = 23120255;" in clean
    assert redact("int x = 23120255;\n").mapping == {}
    assert sanitize("int x = 23120255;\n") == "int x = 23120255;\n"


def test_sanitize_still_returns_text_and_matches_redact() -> None:
    assert sanitize(SOURCE) == redact(SOURCE).text


def test_placeholder_is_not_one_the_code_already_uses() -> None:
    code = "int id_m1 = 0;\nint a_23120255 = id_m1;\n"
    result = redact(code)
    assert "a_23120255" in result.mapping.values()
    assert "id_m1" not in result.mapping
    assert "a_23120255" not in result.text


def test_prompt_has_no_id_and_evidence_with_placeholder_still_gives_a_violation() -> None:
    clean = redact(SOURCE).text
    inverse = {v: k for k, v in redact(SOURCE).mapping.items()}
    ph = inverse["sv_23120255"]
    line = next(
        n for n, text in enumerate(clean.split("\n"), 1) if ph in text and text.startswith("int ")
    )
    client = FakeClient(
        [
            reply(
                {
                    "verdict": "violation",
                    "evidence": [{"line": line, "text": clean.split("\n")[line - 1]}],
                    "reason": f"{ph} recurses but {inverse['s23120255x']} is summed in a loop.",
                }
            )
        ]
    )
    judge, _ = judge_with(client)
    outcome = judge.judge(CASE)

    _, prompt = client.calls[0]
    for name in ("sv_23120255", "s23120255x", "MAX_23120255", "T23120255", "other_22120345"):
        assert name not in prompt
    assert ph in prompt
    assert outcome.result.verdict == "violation"  # not unsure
    assert outcome.result.evidence[0].line == line
    assert outcome.result.evidence[0].text == SOURCE.split("\n")[line - 1]
    assert "sv_23120255" in outcome.result.reason
    assert PLACEHOLDER.search(outcome.result.reason) is None
    for entry in outcome.result.evidence:
        assert PLACEHOLDER.search(entry.text) is None


def test_placeholders_never_reach_the_ta_in_any_verdict() -> None:
    clean = redact(SOURCE).text
    inverse = {v: k for k, v in redact(SOURCE).mapping.items()}
    ph = inverse["s23120255x"]
    for verdict in ("pass", "unsure"):
        answer: dict[str, object] = {"verdict": verdict, "evidence": [], "reason": f"{ph} is fine"}
        client = FakeClient([reply(answer)])
        judge, _ = judge_with(client)
        outcome = judge.judge(CASE)
        assert PLACEHOLDER.search(outcome.result.reason) is None
        assert "s23120255x" in outcome.result.reason
    assert ph in clean


def test_evidence_that_does_not_match_the_code_is_still_unsure() -> None:
    client = FakeClient(
        [
            reply(
                {
                    "verdict": "violation",
                    "evidence": [{"line": 4, "text": "int id_m9(int* a) {}"}],
                    "reason": "x",
                }
            )
        ]
    )
    judge, _ = judge_with(client)
    assert judge.judge(CASE).result.verdict == "unsure"


def test_hard_rules_run_on_the_original_code() -> None:
    constraint = "Do not use `for`."
    result = check(SOURCE, constraint)
    assert result is not None and result.verdict == "violation"
    assert result.evidence[0].text == "    for (int i = 0; i < MAX_23120255; i++) s23120255x += i;"
    banned = check(SOURCE, "Do not call `printf`.")
    assert banned is not None and banned.verdict == "violation"
