"""Both model prompts request Vietnamese explanations without translating code evidence."""

from checker.model_judge import build_prompt, build_verification_prompt


def test_initial_and_verification_prompts_request_vietnamese_reasons() -> None:
    code = "int main() {}"
    prompts = (
        build_prompt("Statement", "Constraint", code),
        build_verification_prompt("Statement", "Constraint", code, [(1, code)]),
    )
    for prompt in prompts:
        assert '"reason": one or two sentences in Vietnamese' in prompt
        assert "JSON keys, verdict values and quoted evidence exactly" in prompt
        assert code in prompt


def test_initial_and_verification_prompts_require_vietnamese_diacritics() -> None:
    code = "int main() {}"
    prompts = (
        build_prompt("Statement", "Constraint", code),
        build_verification_prompt("Statement", "Constraint", code, [(1, code)]),
    )
    for prompt in prompts:
        assert "with full diacritics" in prompt
        assert "never\n  unaccented ASCII Vietnamese" in prompt


def test_initial_and_verification_prompts_include_vietnamese_diacritic_cue() -> None:
    code = "int main() {}"
    prompts = (
        build_prompt("Statement", "Constraint", code),
        build_verification_prompt("Statement", "Constraint", code, [(1, code)]),
    )
    for prompt in prompts:
        assert '"tiếng Việt có dấu đầy đủ"' in prompt
        assert "Đoạn mã vi phạm ràng\n  buộc." in prompt
