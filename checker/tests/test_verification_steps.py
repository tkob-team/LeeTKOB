"""T195, second version: the reason tells the steps before it compares them with the constraint."""

import re

from checker.model_judge import PROMPT_TEMPLATE, VERIFICATION_TEMPLATE

RULES = re.sub(r"\s+", " ", VERIFICATION_TEMPLATE)


def test_the_first_sentence_of_the_reason_tells_the_steps_without_names() -> None:
    assert 'the first sentence of "reason" tells these steps' in RULES
    assert "no name from the code and no name of a known algorithm" in RULES
    assert "The second sentence compares them with what the constraint asks for" in RULES


def test_a_header_or_a_call_in_the_evidence_sends_the_model_to_the_body() -> None:
    assert "A function header or a call shows only a name" in RULES
    assert "read the body it leads to" in RULES


def test_only_the_verification_has_these_rules() -> None:
    assert "shows only a name" not in PROMPT_TEMPLATE
    assert "tells these steps" not in PROMPT_TEMPLATE
