"""Student IDs are masked in preprocessor messages, macro strings and joined literals."""

import pytest

from checker.redact import redact, sanitize

ID = "23120255"


@pytest.mark.parametrize(
    "line",
    [
        f'#pragma message("student {ID} here")',
        f"#warning {ID}",
        f"#error student {ID}",
        f"#  warning   {ID} is mine",
        f'#define OWNER "{ID}"',
        f'#define OWNER(x) "{ID}" x',
    ],
)
def test_an_id_in_a_directive_message_or_macro_string_is_masked(line: str) -> None:
    clean = sanitize(line + "\nint main() {}\n")
    assert ID not in clean
    assert "[MSSV]" in clean
    assert clean.count("\n") == 2


@pytest.mark.parametrize(
    "line",
    [f"#define K {ID}", f"int x = {ID};", "#pragma once", "#pragma omp parallel for"],
)
def test_constants_and_plain_directives_are_unchanged(line: str) -> None:
    assert sanitize(line + "\n") == line + "\n"


def test_an_id_split_over_adjacent_literals_is_masked() -> None:
    clean = sanitize('const char* a = "2312" "0255";\n')
    assert "2312" not in clean and "0255" not in clean
    assert "[MSSV]" in clean


def test_split_literals_on_separate_lines_keep_the_line_count() -> None:
    source = 'const char* a = "2312"\n    "0255"\n    " end";\nint x;\n'
    clean = sanitize(source)
    assert clean.count("\n") == source.count("\n")
    assert "2312" not in clean and "0255" not in clean
    assert clean.split("\n")[3] == "int x;"


@pytest.mark.parametrize("prefix", ["L", "u8", "u", "U"])
def test_prefixed_literals_are_joined_too(prefix: str) -> None:
    clean = sanitize(f'auto a = {prefix}"2312" {prefix}"0255";\n')
    assert "2312" not in clean and "0255" not in clean


def test_an_email_split_over_adjacent_literals_is_masked() -> None:
    clean = sanitize('const char* a = "an@stud" "ent.example.com";\n')
    assert "an@" not in clean and "example.com" not in clean


def test_literals_without_an_identity_are_untouched() -> None:
    source = 'const char* a = "hello " "world";\nconst char* b = "x" "y" "z";\n'
    assert sanitize(source) == source


def test_a_nine_digit_run_split_over_literals_is_not_an_id() -> None:
    source = 'const char* a = "1231" "20255";\n'
    assert sanitize(source) == source


def test_identifier_placeholders_still_work() -> None:
    result = redact(f'#pragma message("{ID}")\nint sv_{ID} = 0;\n')
    assert ID not in result.text
    assert list(result.mapping.values()) == [f"sv_{ID}"]
