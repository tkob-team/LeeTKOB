"""Ambiguous unqualified names imported from a student's namespace must not deduct points."""

import pytest

from checker.hard_rules import check

CONSTRAINT = "Do not call `std::abs`."
HEADER = "#include <cstdlib>\nnamespace custom { int abs(int x) { return x < 0 ? -x : x; } }\n"


@pytest.mark.parametrize(
    "code",
    [
        "namespace solver { using custom::abs; int f() { return abs(-2); } }",
        "int f() { using custom::abs; return abs(-2); }",
        "namespace other { int abs(unsigned int x) { return x; } } "
        "int f() { using other::abs; using std::abs; return abs(2u); }",
    ],
)
def test_custom_import_does_not_produce_wrongful_violation(code: str) -> None:
    result = check(HEADER + code, CONSTRAINT)
    assert result is not None
    assert result.verdict == "unsure"
    assert not result.evidence


@pytest.mark.parametrize(
    "code",
    [
        "using std::abs; int f() { return abs(-2); }",
        "int f() { using custom::abs; return std::abs(-2); }",
        "int f() { using custom::abs; return abs(-2); } int g() { return std::abs(-3); }",
        "int f() { using custom::abs; return abs(-2); } "
        "int g() { using std::abs; return abs(-3); }",
    ],
)
def test_proven_standard_library_call_still_violates(code: str) -> None:
    result = check(HEADER + code, CONSTRAINT)
    assert result is not None
    assert result.verdict == "violation"
    assert result.evidence
