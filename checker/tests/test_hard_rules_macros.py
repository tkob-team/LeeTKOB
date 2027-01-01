"""Macros are read where they stand, as the preprocessor does (T190)."""

import pytest

from checker.hard_rules import check

SORT = "Do not call a library sort function: `std::sort`, `qsort`."
LOOP = "Do not use loop statements: `for`, `while`, `do`-`while`, or `goto`."
OWN = "void ms(int* a, int n) { if (n > 1 && a[1] < a[0]) a[0] = a[1]; }\n"
MAIN = "int main() { int a[2] = {2, 1}; %s; return a[0]; }\n"


def answer(source: str, constraint: str = SORT) -> tuple[str, list[int]]:
    result = check("#include <algorithm>\n" + source, constraint)
    assert result is not None
    return result.verdict, [e.line for e in result.evidence]


@pytest.mark.parametrize(
    "source",
    [
        pytest.param(
            "#define FN(name) void name(int* a, int n)\nFN(sort) { a[0] = n; }\n"
            + MAIN % "sort(a, 2)",
            id="a macro that declares the student's function",
        ),
        pytest.param(
            "using namespace std;\n#define sort my_sort\nvoid sort(int* a, int n) { a[0] = n; }\n"
            + MAIN % "sort(a, 2)",
            id="a macro that renames the student's function",
        ),
        pytest.param(
            OWN + "#define SKIP(x)\n" + MAIN % "SKIP(std::sort(a, a + 2)); ms(a, 2)",
            id="a macro that drops its argument",
        ),
        pytest.param(
            "#include <cstdio>\n#define SHOW(x) puts(#x)\n" + MAIN % "SHOW(std::sort(a, a + 2))",
            id="a macro that prints its argument",
        ),
        pytest.param(
            OWN
            + "#define S(a, n) std::sort(a, a + n)\n#undef S\n#define S(a, n) ms(a, n)\n"
            + MAIN % "S(a, 2)",
            id="a macro that is defined again before its use",
        ),
        pytest.param(
            OWN + "#define SORT_ALL(v) std::sort(v.begin(), v.end())\n" + MAIN % "ms(a, 2)",
            id="a macro that is never used",
        ),
    ],
)
def test_a_macro_that_gives_no_library_call_is_not_a_use(source: str) -> None:
    assert answer(source) == ("pass", [])


def test_an_unused_loop_macro_is_not_a_loop() -> None:
    source = "#define REP(i, n) for (int i = 0; i < n; i++)\nint main() { return 0; }\n"
    assert answer(source, LOOP) == ("pass", [])


@pytest.mark.parametrize(
    ("source", "lines"),
    [
        pytest.param(
            "#define S(a, n) std::sort(a, a + n)\nvoid go(int* a) { S(a, 2); }\n#undef S\n"
            + MAIN % "go(a)",
            [2, 3],
            id="used before it is undefined",
        ),
        pytest.param(
            "#define CALL(space, f, x, y) space::f(x, y)\nint main() {\nint a[2];\nCALL(std,\n"
            "sort,\na, a + 2);\n}\n",
            [5],
            id="a use over several lines",
        ),
        pytest.param(
            "#define CALL(f) f\nint main() {\nint a[2];\nCALL(\n1;\nstd::sort(a, a + 2));\n}\n",
            [7],
            id="the line of the argument, not of the macro name",
        ),
        pytest.param(
            "#define sort std::sort\n" + MAIN % "sort(a, a + 2)",
            [2, 3],
            id="a macro with the name of the function",
        ),
    ],
)
def test_a_macro_that_gives_a_library_call_is_a_use(source: str, lines: list[int]) -> None:
    assert answer(source) == ("violation", lines)


def test_a_macro_with_two_possible_definitions_is_unsure() -> None:
    source = (
        "#if __GNUC_MINOR__ > 2\n#define S(a, n) std::sort(a, a + n)\n#else\n"
        "#define S(a, n) ms(a, n)\n#endif\n"
    )
    assert answer(OWN + source + MAIN % "S(a, 2)") == ("unsure", [])
