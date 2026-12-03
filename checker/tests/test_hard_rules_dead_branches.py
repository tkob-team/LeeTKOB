"""Hard rules ignore code in preprocessor branches that are never compiled."""

import pytest

from checker.hard_rules import check

SORT = "Do not call a library sort function: `std::sort`."
CALL = "  std::sort(a, a + 3);\n"
FN = "void f(int* a) {\n" + CALL + "}\n"


def verdict(source: str, constraint: str = SORT) -> str:
    result = check("#include <algorithm>\n" + source + "int main() {}\n", constraint)
    assert result is not None
    return result.verdict


@pytest.mark.parametrize(
    "guard",
    [
        "#ifdef NEVER\n",
        "#if defined(NEVER)\n",
        "#if defined NEVER && 1\n",
    ],
)
def test_a_branch_guarded_by_an_undefined_macro_is_dead(guard: str) -> None:
    assert verdict(guard + FN + "#endif\n") == "pass"


@pytest.mark.parametrize(
    "guard",
    ["#ifndef NEVER\n", "#if !defined(NEVER)\n", "#if 1\n", "#if !defined NEVER\n"],
)
def test_a_branch_that_is_taken_still_counts(guard: str) -> None:
    assert verdict(guard + FN + "#endif\n") == "violation"


def test_else_of_a_dead_branch_is_live_and_else_of_a_live_branch_is_dead() -> None:
    assert verdict("#ifdef NEVER\nint x;\n#else\n" + FN + "#endif\n") == "violation"
    assert verdict("#if 1\nint x;\n#else\n" + FN + "#endif\n") == "pass"
    assert verdict("#if 0\n" + FN + "#else\nint x;\n#endif\n") == "pass"


def test_elif_branches_follow_the_same_rule() -> None:
    dead = "#ifdef A_\nint x;\n#elif defined(NEVER)\n" + FN + "#else\nint y;\n#endif\n"
    assert verdict(dead) == "pass"
    live = "#ifdef A_\nint x;\n#elif defined(NEVER)\nint z;\n#else\n" + FN + "#endif\n"
    assert verdict(live) == "violation"


def test_a_macro_defined_in_the_file_is_read_in_order() -> None:
    assert verdict("#define FLAG\n#ifdef FLAG\n" + FN + "#endif\n") == "violation"
    assert verdict("#define FLAG\n#undef FLAG\n#ifdef FLAG\n" + FN + "#endif\n") == "pass"
    assert verdict("#ifdef FLAG\n" + FN + "#endif\n#define FLAG\n") == "pass"
    assert verdict("#define MODE 2\n#if MODE > 1\n" + FN + "#endif\n") == "violation"
    assert verdict("#define MODE 2\n#if MODE > 3\n" + FN + "#endif\n") == "pass"
    assert verdict("#define MODE 0\n#if MODE\n" + FN + "#endif\n") == "pass"


def test_a_macro_defined_only_in_a_dead_branch_stays_undefined() -> None:
    source = "#ifdef NEVER\n#define FLAG\n#endif\n#ifdef FLAG\n" + FN + "#endif\n"
    assert verdict(source) == "pass"


def test_nested_groups_inside_a_dead_branch_are_dead() -> None:
    source = "#ifdef NEVER\n#ifndef OTHER\n" + FN + "#endif\n#endif\n"
    assert verdict(source) == "pass"


@pytest.mark.parametrize(
    "guard",
    [
        "#ifdef INT_MAX\n",  # defined by <climits>, which the file may include
        "#ifdef __linux__\n",
        "#ifdef _GLIBCXX_ALGORITHM\n",
        "#if defined(EOF) || defined(NEVER)\n",
        "#if SOMETHING(1)\n",  # a condition that cannot be evaluated here
        "#ifdef __cplusplus\n",
    ],
)
def test_a_condition_that_cannot_be_decided_keeps_the_code_in(guard: str) -> None:
    source = "#include <climits>\n" + guard + FN + "#endif\n"
    assert verdict(source) == "violation"


def test_directives_inside_comments_and_strings_are_not_directives() -> None:
    source = '/*\n#ifdef NEVER\n*/\nconst char* s = "#ifdef NEVER";\n' + FN
    assert verdict(source) == "violation"


def test_line_numbers_do_not_move() -> None:
    source = "#include <algorithm>\n#ifdef NEVER\nint x;\n#endif\nvoid f(int* a) {\n" + CALL + "}\n"
    result = check(source, SORT)
    assert result is not None and [e.line for e in result.evidence] == [6]


def test_the_same_applies_to_a_banned_keyword() -> None:
    dead = "#ifdef NEVER\nvoid g() { for (;;) {} }\n#endif\nint main() {}\n"
    live = "#ifndef NEVER\nvoid g() { for (;;) {} }\n#endif\nint main() {}\n"
    for source, want in ((dead, "pass"), (live, "violation")):
        result = check(source, "Do not use `for`.")
        assert result is not None and result.verdict == want
