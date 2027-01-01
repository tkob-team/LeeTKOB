"""A banned name belongs to the declaration that C++ name lookup finds from its use (T190)."""

import pytest

from checker.hard_rules import check

SORT = "Do not call a library sort function: `std::sort`, `std::ranges::sort`, `qsort`."
LIST = "Do not use these containers: `std::vector`, `std::list`."
GCD = "Do not use a library gcd function: `std::gcd`, `__gcd`."
BODY = "{ a[0] = n; }"


def answer(source: str, constraint: str) -> tuple[str, list[int]]:
    result = check("#include <bits/stdc++.h>\n" + source, constraint)
    assert result is not None
    return result.verdict, [e.line for e in result.evidence]


@pytest.mark.parametrize(
    ("source", "constraint"),
    [
        pytest.param(
            "using namespace std;\nint f(int& list) { return list; }\n", LIST, id="reference"
        ),
        pytest.param(
            "using namespace std;\nstruct P { int a, b; };\n"
            "int main() { auto [gcd, rest] = P{1, 2}; return gcd + rest; }\n",
            GCD,
            id="structured binding",
        ),
        pytest.param(
            "void ms(int*, int) {}\nint main() { int a[2]; void (*sort)(int*, int) = ms; "
            "sort(a, 2); }\n",
            SORT,
            id="function pointer",
        ),
        pytest.param(
            f"namespace {{ void sort(int* a, int n) {BODY} }}\n"
            "int main() { int a[2]; sort(a, 2); }\n",
            SORT,
            id="unnamed namespace",
        ),
        pytest.param(
            f"namespace my {{ inline namespace v1 {{ void sort(int* a, int n) {BODY} }} }}\n"
            "int main() { int a[2]; my::sort(a, 2); }\n",
            SORT,
            id="inline namespace",
        ),
        pytest.param(
            f"namespace a::b {{ void sort(int* a, int n) {BODY} }}\n"
            "namespace a { namespace b { void go(int* x) { sort(x, 2); } } }\n",
            SORT,
            id="nested namespace opened twice",
        ),
        pytest.param(
            f"void qsort(int* a, int n) {BODY}\nint main() {{ int a[2]; ::qsort(a, 2); }}\n",
            SORT,
            id="own global function with a C name",
        ),
        pytest.param(
            f"using namespace std;\nstruct ranges {{ static void sort(int* a, int n) {BODY} }};\n"
            "int main() { int a[2]; ranges::sort(a, 2); }\n",
            SORT,
            id="own class called ranges",
        ),
        pytest.param(
            f"namespace m {{ namespace std {{ void sort(int* a, int n) {BODY} }}\n"
            "void go(int* a) { std::sort(a, 2); } }\n",
            SORT,
            id="own nested namespace called std",
        ),
        pytest.param(
            "struct Text : std::string { size_t go() { return find('a'); } };\n",
            "Do not use `std::find`.",
            id="member of a standard base class",
        ),
    ],
)
def test_the_students_own_name_is_not_a_library_use(source: str, constraint: str) -> None:
    assert answer(source, constraint) == ("pass", [])


@pytest.mark.parametrize(
    ("source", "constraint", "lines"),
    [
        pytest.param(
            "using namespace std;\nint f(int sort) { return sort; }\n"
            "int main() { int a[2]; sort(a, a + 2); }\n",
            SORT,
            [4],
            id="a parameter of another function",
        ),
        pytest.param(
            "using namespace std;\nvoid f() { struct list {}; }\nlist<int> l;\n",
            LIST,
            [4],
            id="a class of another block",
        ),
        pytest.param(
            "using namespace std;\nint main() { int a[2]; sort(a, a + 2); int sort = 1; "
            "return sort; }\n",
            SORT,
            [3],
            id="a variable declared after the call",
        ),
        pytest.param(
            "namespace lib = std::ranges;\nint main() { int a[2]; lib::sort(a); }\n",
            SORT,
            [3],
            id="an alias of a library namespace",
        ),
        pytest.param(
            "using namespace std;\nstruct list { list<int>* next; };\nstd::list<int> l;\n",
            LIST,
            [4],
            id="only the library's class of two",
        ),
    ],
)
def test_a_name_declared_elsewhere_does_not_hide_a_library_use(
    source: str, constraint: str, lines: list[int]
) -> None:
    assert answer(source, constraint) == ("violation", lines)
