import pytest

from checker.redact import normalize_for_reuse


def test_ignores_comments_and_horizontal_spacing_but_retains_line_numbers() -> None:
    before = "int main() {\n\treturn  0; /* first comment */\n}\n"
    after = "  int main()  {\n    return 0; // second comment\n}\n"
    assert (
        normalize_for_reuse(before)
        == normalize_for_reuse(after)
        == (b"int main() {\nreturn 0;\n}\n")
    )
    assert normalize_for_reuse(after.replace("return", "\nreturn")) != normalize_for_reuse(after)


def test_preserves_whitespace_that_separates_tokens() -> None:
    with_separator = "int main() { int a = 1, b = 2; return a+ ++b; }"
    without_separator = "int main() { int a = 1, b = 2; return a++ +b; }"
    assert with_separator.replace(" ", "") == without_separator.replace(" ", "")
    assert normalize_for_reuse(with_separator) is not None
    assert normalize_for_reuse(without_separator) is not None
    assert normalize_for_reuse(with_separator) != normalize_for_reuse(without_separator)


@pytest.mark.parametrize(
    ("before", "after"),
    [
        ('const char* value = "a  b";', 'const char* value = "a b";'),
        ('const char* value = R"(x\n  y)";', 'const char* value = R"(x\n y)";'),
        ("#define VALUE  (1)\nint x = VALUE;", "#define VALUE (1)\nint x = VALUE;"),
        ("int count_12345678 = 1;", "int count_12345679 = 1;"),
    ],
)
def test_keeps_literals_directives_and_original_identifiers(before: str, after: str) -> None:
    assert normalize_for_reuse(before) is not None
    assert normalize_for_reuse(after) is not None
    assert normalize_for_reuse(before) != normalize_for_reuse(after)


@pytest.mark.parametrize("source", ["int main( {", "#define X \\\n  1\nint x = X;"])
def test_falls_back_to_original_hash_for_ambiguous_source(source: str) -> None:
    assert normalize_for_reuse(source) is None
