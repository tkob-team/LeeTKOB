"""A hard rule that raises makes its pair unsure: no stopped worker, no lost points (T191)."""

import pytest

from checker.cli import Constraint, Pair, decide
from checker.semantic import Judgement, SemanticCase

SORT = "Do not call a library sort function: `std::sort`, `qsort`."


class _NoJudge:
    def judge(self, case: SemanticCase) -> Judgement:
        raise AssertionError("a ban list must never reach the model")


@pytest.mark.parametrize("error", [RecursionError, KeyError, MemoryError])
def test_a_hard_rule_that_fails_makes_the_pair_unsure(
    error: type[Exception], monkeypatch: pytest.MonkeyPatch
) -> None:
    def broken(source: str, constraint_text: str) -> None:
        raise error("secret detail of the student's code")

    monkeypatch.setattr("checker.cli.check", broken)
    judged = decide(Pair("p/s", Constraint("C1", SORT), "", "int main() {}\n"), _NoJudge())
    assert (judged.result.verdict, judged.result.evidence) == ("unsure", ())
    assert error.__name__ in judged.result.reason
    assert "secret" not in judged.result.reason
    assert judged.call == {"called": False, "decided_by": "error"}


def test_a_condition_nested_too_deep_for_the_evaluator_does_not_stop_the_checker() -> None:
    source = "#if " + "(" * 20000 + "1" + ")" * 20000 + "\nint x;\n#endif\nint main() {}\n"
    judged = decide(Pair("p/s", Constraint("C1", SORT), "", source), _NoJudge())
    assert judged.result.verdict in ("pass", "unsure")
