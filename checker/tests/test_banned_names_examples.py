"""The examples shared with the lab form (frontend/src/features/lab-authoring/constraint-decider).

The form tells a TA while typing whether the hard rules or the model will decide a constraint. Both
sides run the same file, so the label cannot drift from ``banned_names``.
"""

import json
from pathlib import Path

import pytest

from checker.hard_rules import banned_names

EXAMPLES = json.loads(
    Path(__file__).with_name("banned_names_examples.json").read_text(encoding="utf-8")
)


@pytest.mark.parametrize("example", EXAMPLES, ids=lambda e: ascii(e["text"]))
def test_banned_names_of_the_shared_examples(example: dict[str, object]) -> None:
    assert banned_names(str(example["text"])) == example["names"]
