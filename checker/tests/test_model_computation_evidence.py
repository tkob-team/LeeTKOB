"""The model must cite the computational operation rather than an allowed nearby action."""

from checker.model_judge import PROMPT_TEMPLATE, VERIFICATION_TEMPLATE


def test_required_technique_evidence_is_grounded_in_computation() -> None:
    assert "operations that actually compute the result" in PROMPT_TEMPLATE
    assert "Read exceptions in the constraint carefully" in PROMPT_TEMPLATE
    assert "if the full code confirms it" in VERIFICATION_TEMPLATE
    assert "If the evidence is only ordinary code" in VERIFICATION_TEMPLATE
