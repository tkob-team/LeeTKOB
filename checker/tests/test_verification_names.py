"""T195: the verification judges what the code does, not what its names say.

Checks the text of the prompt only; the effect on a real model is measured in
docs/pa6/t195-verifier-names.md.
"""

import re

from checker.model_judge import VERIFICATION_TEMPLATE

# One line per rule, so that a line break in the template does not matter.
RULES = re.sub(r"\s+", " ", VERIFICATION_TEMPLATE)


def test_names_and_messages_are_no_evidence_in_either_direction() -> None:
    assert "Judge what the code does, not what it is called" in RULES
    assert "not evidence for or against a violation" in RULES
    for source_of_a_claim in ("function", "variable", "message"):
        assert source_of_a_claim in RULES


def test_a_required_technique_is_traced_before_the_conclusion() -> None:
    assert "When the constraint requires a technique, first trace the steps" in RULES
    assert "Only then decide" in RULES


def test_the_rules_name_no_algorithm() -> None:
    # A rule written for one known case would not say anything about the next lab.
    rules = VERIFICATION_TEMPLATE.lower()
    for word in ("sort", "pivot", "partition", "search", "gcd", "euclid", "exponent", "heap"):
        assert word not in rules
