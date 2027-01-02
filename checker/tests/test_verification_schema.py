"""T195: the verification writes its reason before it decides, and the two must agree."""

import json
import re

from checker.model_judge import VERIFICATION_TEMPLATE, VERIFY_SCHEMA, parse_verification

RULES = re.sub(r"\s+", " ", VERIFICATION_TEMPLATE)


def test_the_schema_asks_for_the_reason_before_the_decision() -> None:
    properties = VERIFY_SCHEMA["properties"]
    assert isinstance(properties, dict)
    assert list(properties) == ["reason", "confirmed"]
    assert VERIFY_SCHEMA["required"] == ["reason", "confirmed"]
    assert VERIFY_SCHEMA["additionalProperties"] is False


def test_the_prompt_requires_a_decision_that_agrees_with_the_reason() -> None:
    assert 'Write "reason" first, then set "confirmed" to what the reason concludes' in RULES
    assert 'does not break the constraint, "confirmed" is false' in RULES


def test_both_field_orders_are_read() -> None:
    fields: dict[str, object] = {"reason": "r", "confirmed": True}
    for order in (["reason", "confirmed"], ["confirmed", "reason"]):
        parsed = parse_verification(json.dumps({name: fields[name] for name in order}))
        assert parsed is not None and parsed.confirmed is True and parsed.reason == "r"
