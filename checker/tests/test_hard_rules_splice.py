"""Hard rules read the code as the compiler does after joining backslash-newline pairs."""

import pytest

from checker.hard_rules import check

HEAD = "#include <algorithm>\nint main() {\n  int a[3] = {3, 1, 2};\n"
SORT = "Do not call a library sort function: `std::sort`."
FOR = "Do not use `for`."


def rows(source: str, constraint: str) -> tuple[str, list[int]]:
    result = check(source, constraint)
    assert result is not None
    return result.verdict, [e.line for e in result.evidence]


@pytest.mark.parametrize(
    "call",
    [
        "std::so\\\nrt(a, a + 3);",
        "std::\\\nsort(a, a + 3);",
        "st\\\nd::sort(a, a + 3);",
        "std::s\\\no\\\nrt(a, a + 3);",
        "std::so\\  \nrt(a, a + 3);",
        "std::so\\\r\nrt(a, a + 3);",
    ],
)
def test_a_banned_name_split_by_a_line_join_is_a_violation_on_its_first_line(call: str) -> None:
    verdict, found = rows(HEAD + "  " + call + "\n}\n", SORT)
    assert (verdict, found) == ("violation", [4])


def test_a_split_keyword_is_a_violation() -> None:
    source = "int main() {\n  fo\\\nr (int i = 0; i < 3; i++) {}\n}\n"
    assert rows(source, FOR) == ("violation", [2])


def test_lines_after_a_join_keep_their_original_numbers() -> None:
    source = HEAD + "  std::so\\\nrt(a, a + 3);\n  int x = 1;\n  std::sort(a, a + 3);\n}\n"
    assert rows(source, SORT) == ("violation", [4, 7])


def test_a_macro_body_split_by_a_line_join_is_followed() -> None:
    source = HEAD.replace("int main", "#define GO std::so\\\nrt\nint main") + "  GO(a, a + 3);\n}\n"
    verdict, found = rows(source, SORT)
    assert verdict == "violation" and 2 in found


def test_a_comment_continued_by_a_join_hides_the_next_line() -> None:
    source = HEAD + "  // not a call \\\n  std::sort(a, a + 3);\n}\n"
    assert rows(source, SORT)[0] == "pass"


def test_no_join_means_no_change() -> None:
    assert rows(HEAD + "  std::sort(a, a + 3);\n}\n", SORT) == ("violation", [4])
    assert rows(HEAD + "  int s = 0;\n}\n", SORT)[0] == "pass"
