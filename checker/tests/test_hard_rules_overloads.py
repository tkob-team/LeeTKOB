"""The same name twice: which function a call means depends on its arguments (T190)."""

import pytest

from checker.hard_rules import check

SORT = "Do not call a library sort function: `std::sort`, `std::stable_sort`."
SWAP = "Do not call `swap`."
HEAD = "#include <bits/stdc++.h>\nusing namespace std;\n"


def answer(source: str, constraint: str = SORT) -> tuple[str, list[int]]:
    result = check(HEAD + source, constraint)
    assert result is not None
    return result.verdict, [e.line for e in result.evidence]


@pytest.mark.parametrize(
    "source",
    [
        pytest.param(
            "void sort(vector<int>& v) {\n  sort(v.begin(), v.end());\n}\n"
            "int main() { vector<int> v{2, 1}; sort(v); }\n",
            id="same name, other number of parameters",
        ),
        pytest.param(
            "void sort(vector<int>& v, int n) {\n  sort(v.begin(), v.begin() + n);\n}\n",
            id="same name, other parameter types",
        ),
        pytest.param(
            "void sort(int* a, int n) {\n  std::sort(a, a + n);\n}\n",
            id="same name, call written with std::",
        ),
        pytest.param(
            "struct Sorter { void sort(vector<int>& v) {\n  ::sort(v.begin(), v.end()); } };\n",
            id="a member that calls the function outside",
        ),
    ],
)
def test_a_wrapper_with_the_banned_name_is_a_violation(source: str) -> None:
    """The easiest way around the ban: an own ``sort`` that only calls ``std::sort``."""
    assert answer(source) == ("violation", [4])


@pytest.mark.parametrize(
    "source",
    [
        pytest.param(
            "void sort(int* a, int n) { if (n > 1) sort(a, n - 1); }\n"
            "int main() { int a[2]; sort(a, 2); }\n",
            id="a call that the own overload takes",
        ),
        pytest.param(
            "namespace g { struct S { int v; }; void sort(S& s) { s.v = 0; } }\n"
            "int main() { g::S s{1}; sort(s); }\n",
            id="found in the namespace of the argument",
        ),
        pytest.param(
            "struct Deck { int v; friend void sort(Deck& d) { d.v = 0; } };\n"
            "int main() { Deck d{1}; sort(d); }\n",
            id="a friend found through its class",
        ),
        pytest.param(
            "struct It { int* p; operator int() const { return *p; } };\n"
            "void sort(int a, int b) { (void)(a + b); }\n"
            "int main() { int x = 1; It i{&x}; sort(i, 2); }\n",
            id="an argument that converts",
        ),
    ],
)
def test_a_call_of_the_students_overload_is_not_a_violation(source: str) -> None:
    assert answer(source) == ("pass", [])


def test_the_members_of_a_standard_and_an_own_class_are_told_apart() -> None:
    own = "struct V { int a = 0; void swap(V& o) { a = o.a; } };\n"
    assert answer(own + "int main() { V x, y; x.swap(y); }\n", SWAP) == ("pass", [])
    library = "int main() { vector<int> x, y; x.swap(y); }\n"
    assert answer(own + library, SWAP) == ("violation", [4])


GCD = "Do not use a library gcd function: `std::gcd`."
OWN_GCD = "long long gcd(long long a, long long b) { return b ? gcd(b, a % b) : a; }\n"


def test_an_own_gcd_that_loses_to_the_library_template_is_unsure() -> None:
    """C++ calls std::gcd here; the student wrote, and meant, the own function."""
    assert answer(OWN_GCD + "int main() { int a = 4, b = 6; gcd(a, b); }\n", GCD) == ("unsure", [])
    elements = "int main() { vector<int> v{4, 6}; gcd(v[0], v[1]); }\n"
    assert answer(OWN_GCD + elements, GCD) == ("unsure", [])


def test_an_own_gcd_that_cpp_really_calls_passes() -> None:
    exact = "int main() { long long a = 4, b = 6; gcd(a, b); }\n"
    assert answer(OWN_GCD + exact, GCD) == ("pass", [])
    # <iostream> does not declare std::gcd, so there is nothing else to call.
    source = "#include <iostream>\nusing namespace std;\n" + OWN_GCD + "int x = gcd(4, 6);\n"
    result = check(source, GCD)
    assert result is not None and result.verdict == "pass"
