"""Uses that a person has to judge are unsure, never a violation (labels of T190)."""

import pytest

from checker.hard_rules import check

LIST = "Do not use these containers: `std::vector`, `std::list`."
LOOP = "Do not use loop statements: `for`, `while`, `do`-`while`, or `goto`."
CHECK = "#define CHECK(x) do { if (!(x)) return 1; } while (0)\n"


def answer(source: str, constraint: str) -> tuple[str, list[int]]:
    result = check("#include <bits/stdc++.h>\n" + source, constraint)
    assert result is not None
    return result.verdict, [e.line for e in result.evidence]


@pytest.mark.parametrize(
    "alias",
    [
        "using Row = std::vector<int>;\n",
        "typedef std::vector<int> Row;\n",
        "template <class T> using Row = std::vector<T>;\n",
        "using Row = std::vector<int>;\nusing Table = std::list<Row>;\n",
    ],
)
def test_an_alias_of_a_banned_type_that_is_never_used_is_unsure(alias: str) -> None:
    assert answer(alias + "int main() { return 0; }\n", LIST) == ("unsure", [])


def test_an_alias_that_is_used_is_a_violation_on_both_lines() -> None:
    direct = "using Row = std::vector<int>;\nint main() { Row r; }\n"
    assert answer(direct, LIST) == ("violation", [2, 3])
    chain = "using Row = std::vector<int>;\nusing Mine = Row;\nint main() { Mine m; }\n"
    assert answer(chain, LIST) == ("violation", [2, 3, 4])


def test_an_unused_alias_is_not_evidence_beside_a_real_use() -> None:
    source = "using Row = std::vector<int>;\nint main() { std::list<int> l; }\n"
    assert answer(source, LIST) == ("violation", [3])


def test_a_class_written_in_a_typedef_is_not_an_alias() -> None:
    source = "typedef struct { std::vector<int> v; } Box;\nint main() { return 0; }\n"
    assert answer(source, LIST) == ("violation", [2])


def test_do_while_zero_from_a_macro_is_unsure() -> None:
    assert answer(CHECK + "int main() { CHECK(true); }\n", LOOP) == ("unsure", [])


def test_other_loops_from_a_macro_are_still_violations() -> None:
    real = "#define AGAIN(x) do { x; } while (x)\nint main() { int n = 3; AGAIN(n--); }\n"
    assert answer(real, LOOP) == ("violation", [2, 3])
    inside = CHECK + "int main() {\nCHECK(true);\nwhile (false) {}\n}\n"
    assert answer(inside, LOOP) == ("violation", [5])


def test_do_while_zero_written_by_hand_is_still_a_violation() -> None:
    assert answer("int main() { do { } while (0); }\n", LOOP) == ("violation", [2])


def test_do_while_is_not_the_while_statement() -> None:
    source = "int main() { int i = 0; do { i++; } while (i < 3); }\n"
    assert answer(source, "Do not use `while`.") == ("pass", [])


def test_break_in_a_switch_is_unsure_and_in_a_loop_a_violation() -> None:
    ban = "Do not use `break`."
    switch = "int main() {\nint x = 0;\nswitch (x) {\ncase 0: break;\n}\n"
    assert answer(switch + "}\n", ban) == ("unsure", [])
    assert answer(switch + "for (;;) break;\n}\n", ban) == ("violation", [7])
    nested = "int main() { switch (1) { case 1:\nfor (;;) { break; }\n} }\n"
    assert answer(nested, ban) == ("violation", [3])


@pytest.mark.parametrize("place", ["using my::sort;\nint main() {", "int main() { using my::sort;"])
def test_an_own_function_imported_under_the_banned_name_is_unsure(place: str) -> None:
    source = f"namespace my {{ void sort(int* a, int n) {{ a[0] = n; }} }}\n{place}\n"
    call = "int a[2]; sort(a, 2); }\n"
    assert answer(source + call, "Do not call `std::sort`.") == ("unsure", [])
