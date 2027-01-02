"""Long and deeply nested sources get an answer from check() itself (T190)."""

import pytest

from checker.hard_rules import check

SORT = "Do not call a library sort function: `std::sort`, `qsort`."
LONGEST = 65_536  # bytes of code that the API accepts (SubmissionRequestParser.MAX_CODE_BYTES)


@pytest.mark.parametrize("condition", ["(" * 5000 + "1" + ")" * 5000, "!" * 5000 + "1"])
def test_a_condition_that_is_nested_too_deeply_is_unsure(condition: str) -> None:
    result = check(f"#if {condition}\n#endif\nint main() {{}}\n", SORT)
    assert result is not None
    assert (result.verdict, result.evidence) == ("unsure", ())
    assert result.reason == "the source is nested too deeply to decide"


def test_the_longest_ordinary_source_is_decided_within_the_step_limit() -> None:
    """The limit stops hostile files only: a full-size file still gets a real verdict."""
    part = "int f%d(std::vector<int>& v) { int s = 0; for (int x : v) s += x; return s; }\n"
    source = "#include <algorithm>\n#include <vector>\n"
    number = 0
    while len(source) + 200 < LONGEST:
        source += part % number
        number += 1
    clean = check(source, SORT)
    assert clean is not None and clean.verdict == "pass"
    last = source + "void g(std::vector<int>& v) { std::sort(v.begin(), v.end()); }\n"
    found = check(last, SORT)
    assert found is not None and found.verdict == "violation"
    assert [e.line for e in found.evidence] == [last.count("\n")]
