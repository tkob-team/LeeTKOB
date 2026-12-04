"""A ban on `new` also covers calling the allocation function by name."""

import pytest

from checker.hard_rules import check

NEW = "Do not use `new`."


def verdict(body: str, pre: str = "") -> str:
    source = "#include <new>\n" + pre + "int main() {\n" + body + "\n}\n"
    result = check(source, NEW)
    assert result is not None
    return result.verdict


@pytest.mark.parametrize(
    "call",
    [
        "int* p = (int*)::operator new(4);",
        "int* p = (int*)operator new(4);",
        "int* p = (int*)operator new[](16);",
        "int* p = (int*)::operator new(4, std::nothrow);",
        "int* p = (int*)::operator  new (4);",
        "void* (*f)(unsigned long) = &::operator new;",
    ],
)
def test_calling_operator_new_is_a_violation(call: str) -> None:
    assert verdict(call) == "violation"


def test_the_new_expression_is_still_a_violation() -> None:
    assert verdict("int* p = new int;") == "violation"


@pytest.mark.parametrize(
    "body",
    [
        "int* p = (int*)std::malloc(4); std::free(p);",
        "int renew = 0; int news = 1; int operator_new = 2;",
        'const char* s = "operator new";',
        "// operator new\nint x = 0;",
    ],
)
def test_other_allocation_and_look_alikes_are_not(body: str) -> None:
    assert verdict(body) == "pass"


def test_declaring_your_own_operator_new_is_not_a_use() -> None:
    pre = "#include <cstdlib>\nvoid* operator new(unsigned long n) { return std::malloc(n); }\n"
    assert verdict("int x = 0;", pre) == "pass"


def test_other_bans_are_not_affected() -> None:
    result = check("int main() { ::operator new(4); }\n", "Do not use `for`.")
    assert result is not None and result.verdict == "pass"
