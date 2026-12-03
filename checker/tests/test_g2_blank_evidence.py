"""G2: evidence must quote a real, non-blank line of the code the model saw (fake model)."""

import pytest
from test_model_judge import CONSTRAINT, STATEMENT, FakeClient, judge_with, reply

from checker.semantic import SemanticCase

SOURCE = (
    "#include <iostream>\n"
    "// note: the loop below is on purpose\n"
    "int main() {\n"
    "  long s = 0; /* block\n"
    "  comment */\n"
    "  for (int i = 0; i < 3; i++) s += i;\n"
    "\n"
    "  std::cout << s;\n"
    "}\n"
)
CASE = SemanticCase(STATEMENT, "C2", CONSTRAINT, SOURCE)


def judge(evidence: list[dict[str, object]]) -> str:
    answer = {"verdict": "violation", "evidence": evidence, "reason": "not recursive"}
    client = FakeClient([reply(answer)])
    return judge_with(client)[0].judge(CASE).result.verdict


@pytest.mark.parametrize("line", [2, 5, 7])
def test_empty_text_on_a_blank_cleaned_line_is_unsure(line: int) -> None:
    # line 2 is a comment, 5 the end of a block comment, 7 an empty line
    assert judge([{"line": line, "text": ""}]) == "unsure"


@pytest.mark.parametrize("text", ["   ", "\t", " \t "])
def test_whitespace_only_text_is_unsure(text: str) -> None:
    assert judge([{"line": 7, "text": text}]) == "unsure"


def test_one_blank_entry_among_real_ones_makes_the_answer_unsure() -> None:
    real = {"line": 6, "text": "for (int i = 0; i < 3; i++) s += i;"}
    assert judge([real, {"line": 2, "text": ""}]) == "unsure"


def test_a_real_line_still_gives_a_violation() -> None:
    assert judge([{"line": 6, "text": "for (int i = 0; i < 3; i++) s += i;"}]) == "violation"
