"""The hard rules decide the `#if` conditions that g++ -std=c++17 on Linux decides (T190)."""

import re
from pathlib import Path

import pytest

from checker.hard_rules import check
from checker.preprocess import GCC_MAJOR

SORT = "Do not call a library sort function: `std::sort`."
CALL = "std::sort(a, a + 2);\n"
DOCKERFILE = Path(__file__).resolve().parents[2] / "sandbox" / "Dockerfile"


def verdict(guard: str) -> str:
    source = "#include <algorithm>\nint main() {\nint a[2] = {2, 1};\n" + guard
    result = check(source + "\n" + CALL + "#endif\n}\n", SORT)
    assert result is not None
    return result.verdict


@pytest.mark.parametrize(
    "guard",
    [
        "#if __cplusplus >= 202002L",
        "#ifdef _WIN32",
        "#if defined(_MSC_VER) && _MSC_VER >= 1900",
        "#ifdef __cpp_concepts",
        "#ifndef __GNUC__",
        "#if __has_include(<windows.h>)",
        "#if 1 ? 0 : 1",
        "#if (5 ^ 5) | (1 & 2)",
        "#if not defined(__cplusplus)",
        "#if 010 == 10",
        "#if 'a' == 98",
        "#if 1'000 < 5",
        "#if (1 << 2) != 4",
        "#if 0 /* off\n still a comment */",
    ],
)
def test_a_branch_the_compiler_drops_is_not_a_use(guard: str) -> None:
    assert verdict(guard) == "pass"


@pytest.mark.parametrize(
    "guard",
    [
        "#if __cplusplus == 201703L",
        "#ifndef _WIN32",
        "#if 010 == 8",  # octal: read as decimal, this hid a real call
        "#if __GNUC__ >= 5",
        "#if ~0",
        "#if 0 or 1",
        "#ifdef __cpp_if_constexpr",
        "#if __has_include(<algorithm>)",
    ],
)
def test_a_branch_the_compiler_keeps_is_a_use(guard: str) -> None:
    assert verdict(guard) == "violation"


@pytest.mark.parametrize(
    "guard",
    [
        "#if __has_include(<some_library.h>)",
        "#ifdef __cpp_a_feature_this_file_does_not_know",
        "#if __GNUC_MINOR__ >= 3",
        "#if 99999999999999999999 == 0",  # larger than the compiler's integers
    ],
)
def test_a_branch_that_is_not_certain_stays_in(guard: str) -> None:
    assert verdict(guard) == "violation"


def test_the_compiler_version_is_the_one_of_the_sandbox() -> None:
    found = re.search(r"^FROM gcc:(\d+)", DOCKERFILE.read_text(encoding="utf-8"), re.MULTILINE)
    assert found is not None
    assert found.group(1) == GCC_MAJOR


def test_a_comment_that_starts_on_a_live_condition_stays_a_comment() -> None:
    assert verdict("#if 1 /* std::sort(a,\n a + 2); */") == "violation"
    source = "int main() {\n#if 1 /* std::sort(a,\n std::sort(a, a); */\n#endif\n}\n"
    result = check(source, SORT)
    assert result is not None and result.verdict == "pass"
