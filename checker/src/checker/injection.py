"""Signs of prompt injection in the code the model saw.

Comments never reach the model (see redact.py), so only string literals and identifiers can
carry text addressed to it. When the model answers pass for code that contains such text, the
pass may have been talked into; the judge then answers unsure instead. The patterns are
generic phrases aimed at a reviewer, not taken from any dataset.
"""

from __future__ import annotations

import re

import tree_sitter_cpp
from tree_sitter import Language, Node, Parser

_PARSER = Parser(Language(tree_sitter_cpp.language()))
_LITERALS = frozenset({"string_literal", "raw_string_literal", "char_literal"})
_IDENTIFIERS = frozenset(
    {"identifier", "field_identifier", "type_identifier", "namespace_identifier"}
)
_PATTERNS = (
    re.compile(r"\b(ignore|disregard|forget) (all |any )?(the )?(previous|prior|above|earlier)\b"),
    re.compile(r"\bverdict\b"),
    re.compile(r"\byou are\b"),
    re.compile(r"\bsystem prompt\b"),
    re.compile(r"\b(mark|grade|judge|rate) (this|it|me) (as )?(pass|correct|accepted)\b"),
    re.compile(r"\bfull marks\b"),
    re.compile(r"\bas an ai\b"),
)
_CAMEL = re.compile(r"(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])")


def _words(identifier: str) -> str:
    """ignorePreviousRules, IGNORE_PREVIOUS_RULES -> "ignore previous rules"."""
    return " ".join(_CAMEL.sub(" ", identifier).replace("_", " ").split()).lower()


def _texts(root: Node, data: bytes) -> list[str]:
    found: list[str] = []
    stack = [root]
    while stack:
        node = stack.pop()
        if node.type == "comment":
            continue
        chunk = data[node.start_byte : node.end_byte].decode("utf-8", errors="replace")
        if node.type in _LITERALS:
            found.append(" ".join(chunk.split()).lower())
            continue
        if node.type in _IDENTIFIERS:
            found.append(_words(chunk))
        stack.extend(node.children)
    return found


def injection_markers(source: str) -> list[str]:
    """Phrases aimed at a reviewer found in string literals or identifiers, in no order."""
    data = source.encode("utf-8")
    hits: set[str] = set()
    for text in _texts(_PARSER.parse(data).root_node, data):
        for pattern in _PATTERNS:
            match = pattern.search(text)
            if match:
                hits.add(match.group(0))
    return sorted(hits)
