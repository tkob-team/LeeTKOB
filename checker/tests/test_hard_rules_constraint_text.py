"""What a TA writes around the banned names of a ban list (labels of T190)."""

import json
from pathlib import Path

import pytest

from checker.constraint_text import advised_names
from checker.hard_rules import banned_names, check

EVAL = Path(__file__).resolve().parents[2] / "eval"
NEW = "#include <vector>\nint main() {\nint* p = new int[2];\ndelete[] p;\n}\n"
VECTOR = NEW.replace("delete[] p;", "std::vector<int> v; delete[] p;")


@pytest.mark.parametrize(
    ("text", "advised"),
    [
        ("Do not use `std::vector`. Use `new` and `delete[]` instead.", {"new", "delete[]"}),
        ("Do not use `std::vector`; `malloc` and `new` are allowed.", {"malloc", "new"}),
        ("Do not use `std::sort`, write `merge_sort` yourself.", {"merge_sort"}),
        ("Do not use `std::vector` (you may use `new`).", {"new"}),
        (
            "Do not use `std::vector`, but `new`, `delete` and `malloc` are fine.",
            {"new", "delete", "malloc"},
        ),
        ("Do not use `std::vector` but `new` is allowed.", {"new"}),
        ("Do not use any container except `std::array`.", {"std::array"}),
        ("Do not use `a` or `b`, and use `c` or `d` instead.", {"c", "d"}),
        ("Do not use `a`. Use `b` instead of `a`.", {"b"}),
        ("Do not use `a`. Use `b`, `c` or `d`.", {"b", "c", "d"}),
        ("Do not use `a`. `b`, `c` and `d` are allowed.", {"b", "c", "d"}),
        # Still banned.
        ("Do not use `a`, `b`, `c` is fine.", {"c"}),
        ("Do not use `a`. `b` is not allowed either.", set()),
        ("Do not use `a`. You must not use `b`.", set()),
        ("Do not use `a` instead of your own `b`.", set()),
        ("Do not use `a`. Use `b` instead. `c` counts as a library sort.", {"b"}),
        ("Do not use `a`. Use `b` without `c`.", {"b"}),
        ("Do not use `a`. Use of `b` is forbidden.", set()),
        ("Do not use `a`. Any call to `b` is not allowed.", set()),
        ("Do not use `a`. Call to `b` is banned.", set()),
        ("Do not use `a` or use `b`.", set()),
        ("Do not use any of these. `a`, `b` (recursion is allowed).", set()),
        ("Do not use:\n- `a`\n- `b`", set()),
        ("Do not use `a` or `b`. Only in tests, `b` is allowed.", set()),
        ("Do not call a function that can iterate for you: `a`, `b`.", set()),
    ],
)
def test_the_names_a_constraint_allows_or_recommends(text: str, advised: set[str]) -> None:
    assert advised_names(text) == advised


def test_every_name_of_the_eval_constraints_stays_banned() -> None:
    texts = [
        c["text"]
        for file in sorted(EVAL.glob("*/problems/*/constraints.json"))
        for c in json.loads(file.read_text(encoding="utf-8"))
    ]
    bans = [text for text in texts if banned_names(text) is not None]
    assert bans
    assert [text for text in bans if advised_names(text)] == []


@pytest.mark.parametrize(
    "text",
    [
        "Do not use `std::vector`. Use `new` and `delete[]` instead.",
        "Do not use `std::vector`; `malloc`, `new` and `delete` are allowed.",
    ],
)
def test_only_an_allowed_name_is_unsure_and_says_so(text: str) -> None:
    result = check(NEW, text)
    assert result is not None
    assert (result.verdict, result.evidence) == ("unsure", ())
    assert "`new`" in result.reason and "allows or recommends" in result.reason


def test_a_banned_name_beside_an_allowed_one_is_a_violation_on_its_own_line() -> None:
    result = check(VECTOR, "Do not use `std::vector`. Use `new` and `delete[]` instead.")
    assert result is not None
    assert (result.verdict, [e.line for e in result.evidence]) == ("violation", [4])


def test_a_solution_without_any_of_the_names_passes() -> None:
    result = check("int main() {}\n", "Do not use `std::vector`. Use `new` instead.")
    assert result is not None and result.verdict == "pass"


@pytest.mark.parametrize("name", ["<algorithm>", "#include", "std::vector<int>", "+=", "if", "std"])
def test_a_banned_name_that_is_not_a_cpp_identifier_is_unsure(name: str) -> None:
    source = "#include <algorithm>\nint main() { int a[2] = {2, 1}; %s; return a[0]; }\n"
    text = f"Do not use `{name}` or `std::sort`."
    clean = check(source % "a[0] = 1", text)
    assert clean is not None and clean.verdict == "unsure"
    assert f"`{name}`" in clean.reason
    # The names that can be checked still are.
    sort = check(source % "std::sort(a, a + 2)", text)
    assert sort is not None and sort.verdict == "violation"


@pytest.mark.parametrize("name", ["std::sort()", "delete[]", "do", "::qsort"])
def test_the_usual_spellings_of_a_name_can_be_checked(name: str) -> None:
    result = check("int main() {}\n", f"Do not use `{name}`.")
    assert result is not None and result.verdict == "pass"


def test_the_member_sort_of_a_list_is_a_violation_of_a_plain_sort_ban() -> None:
    source = "#include <list>\nint main() { std::list<int> l{2, 1}; l.sort(); }\n"
    result = check(source, "Do not use `sort`.")
    assert result is not None and result.verdict == "violation"
