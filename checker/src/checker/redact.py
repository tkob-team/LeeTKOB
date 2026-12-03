"""Prepare student code before it leaves the machine.

Comments are replaced by spaces (line breaks kept, so every line keeps its number). Inside
string and character literals only, text that looks like a student ID (8 digits) or an email
address is masked; numeric constants in the code are left as they are. An identifier (variable,
function, type, macro, label) that contains a run of exactly 8 digits is replaced by a
placeholder (``id_m1``, ``id_m2`` ...), the same one for the same name; ``Redacted.mapping``
maps each placeholder back so the model's answer can be restored before it is checked or shown.
A person's name inside an identifier cannot be detected and is not masked.
"""

from __future__ import annotations

import re
from dataclasses import dataclass

import tree_sitter_cpp
from tree_sitter import Language, Node, Parser

_PARSER = Parser(Language(tree_sitter_cpp.language()))
_EMAIL = re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*\.[A-Za-z]{2,}")
_STUDENT_ID = re.compile(r"(?<!\d)\d{8}(?!\d)")
_LITERALS = frozenset({"string_literal", "raw_string_literal", "char_literal"})
_IDENTIFIERS = frozenset(
    {
        "identifier",
        "field_identifier",
        "type_identifier",
        "namespace_identifier",
        "statement_identifier",
    }
)
_WORD = re.compile(r"[A-Za-z0-9_]+")
_PLACEHOLDER = re.compile(r"\bid_m\d+\b")
_RAW_TEXT = frozenset({"preproc_arg"})  # macro body: raw text, not parsed into identifiers


@dataclass(frozen=True)
class Redacted:
    text: str  # comment-free code, identities masked, same line numbers
    mapping: dict[str, str]  # placeholder -> original identifier

    def restore(self, text: str) -> str:
        """Put the original identifiers back wherever a placeholder of this code appears."""
        if not self.mapping:
            return text
        return _PLACEHOLDER.sub(lambda m: self.mapping.get(m.group(0), m.group(0)), text)


def mask_identity(text: str) -> str:
    return _STUDENT_ID.sub("[MSSV]", _EMAIL.sub("[EMAIL]", text))


def _nodes(root: Node) -> list[Node]:
    """Comment and literal nodes, outermost only, in source order."""
    found: list[Node] = []
    stack = [root]
    while stack:
        node = stack.pop()
        if node.type == "comment" or node.type in _LITERALS or node.type in _RAW_TEXT:
            found.append(node)
            continue
        if node.type in _IDENTIFIERS and _STUDENT_ID.search(
            (node.text or b"").decode("utf-8", "replace")
        ):
            found.append(node)
            continue
        stack.extend(reversed(node.children))
    return found


def _used_names(source: str) -> set[str]:
    return set(_WORD.findall(source))


def redact(source: str) -> Redacted:
    """Comment-free code with identities masked and the same line numbers, plus the mapping.

    Trailing whitespace (including what a removed comment leaves) is dropped from each line.
    """
    data = source.encode("utf-8")
    taken = _used_names(source)
    placeholders: dict[str, str] = {}  # original identifier -> placeholder

    def placeholder_for(name: str) -> str:
        if name not in placeholders:
            number = len(placeholders) + 1
            while f"id_m{number}" in taken:
                number += 1
            taken.add(f"id_m{number}")
            placeholders[name] = f"id_m{number}"
        return placeholders[name]

    def mask_word(match: re.Match[str]) -> str:
        word = match.group(0)
        if word[0].isdigit() or not _STUDENT_ID.search(word):
            return word  # a number (a constant), or a name without an ID
        return placeholder_for(word)

    parts: list[str] = []
    cursor = 0
    for node in _nodes(_PARSER.parse(data).root_node):
        parts.append(data[cursor : node.start_byte].decode("utf-8", errors="replace"))
        chunk = data[node.start_byte : node.end_byte].decode("utf-8", errors="replace")
        if node.type == "comment":
            parts.append("".join(c if c in "\r\n" else " " for c in chunk))
        elif node.type in _LITERALS:
            parts.append(mask_identity(chunk))
        else:  # an identifier, or a macro body whose names are found by their characters
            parts.append(_WORD.sub(mask_word, chunk))
        cursor = node.end_byte
    parts.append(data[cursor:].decode("utf-8", errors="replace"))
    text = "\n".join(line.rstrip() for line in "".join(parts).split("\n"))
    return Redacted(text, {p: name for name, p in placeholders.items()})


def sanitize(source: str) -> str:
    """The masked text only (see ``redact``)."""
    return redact(source).text
