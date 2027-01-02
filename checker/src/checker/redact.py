"""Prepare student code before it leaves the machine.

Comments are replaced by spaces (line breaks kept, so every line keeps its number). Inside
string and character literals only, text that looks like a student ID (8 digits) or an email
address is masked; numeric constants in the code are left as they are. An identifier (variable,
function, type, macro, label) that contains a run of exactly 8 digits is replaced by a
placeholder (``id_m1``, ``id_m2`` ...), the same one for the same name; ``Redacted.mapping``
maps each placeholder back so the model's answer can be restored before it is checked or shown.
Adjacent string literals are read as one string, and the text of ``#pragma``, ``#warning``,
``#error`` and of macro strings is masked too. A person's name inside an identifier cannot be
detected and is not masked; an ID written with dashes, spaces or underscores between its
digits is not recognised either.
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
_JOINED = frozenset({"concatenated_string"})  # "2312" "0255" is one string after translation
_PATHS = frozenset({"system_lib_string"})  # #include <...>
_LITERAL = r'(?:u8|u|U|L)?"(?:[^"\\\n]|\\.)*"'
_LITERAL_RE = re.compile(_LITERAL)
_RUN = re.compile(rf"{_LITERAL}(?:\s*{_LITERAL})*", re.DOTALL)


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


def _mask_runs(text: str) -> str:
    """Mask identities in string literals of ``text``, reading adjacent literals as one string.

    The masked content goes into the first literal of a run and the others become empty, so
    the spacing and the line breaks between them stay.
    """

    def one(match: re.Match[str]) -> str:
        run = match.group(0)
        parts = list(_LITERAL_RE.finditer(run))
        contents = [p.group(0)[p.group(0).index('"') + 1 : -1] for p in parts]
        joined = "".join(contents)
        masked = mask_identity(joined)
        if masked == joined:
            return run
        result, position = "", 0
        for number, part in enumerate(parts):
            literal = part.group(0)
            result += run[position : part.start()]
            result += literal[: literal.index('"') + 1] + (masked if number == 0 else "") + '"'
            position = part.end()
        return result

    return _RUN.sub(one, text)


def _nodes(root: Node) -> list[Node]:
    """Comment and literal nodes, outermost only, in source order."""
    found: list[Node] = []
    stack = [root]
    while stack:
        node = stack.pop()
        if (
            node.type == "comment"
            or node.type in _LITERALS
            or node.type in _RAW_TEXT
            or node.type in _JOINED
            or node.type in _PATHS
        ):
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
        elif node.type in _LITERALS or node.type in _PATHS:
            parts.append(mask_identity(chunk))
        elif node.type in _JOINED:
            joined = _mask_runs(chunk)
            parts.append(mask_identity(joined) if 'R"' in chunk else joined)
        elif node.type in _RAW_TEXT:
            # A macro body or the message of #pragma, #warning and #error. A message is not a
            # constant, so an ID in it is masked; a plain number in a macro body is not.
            text = _mask_runs(_WORD.sub(mask_word, chunk))
            message = node.parent is not None and node.parent.type == "preproc_call"
            parts.append(mask_identity(text) if message else text)
        else:  # an identifier
            parts.append(_WORD.sub(mask_word, chunk))
        cursor = node.end_byte
    parts.append(data[cursor:].decode("utf-8", errors="replace"))
    text = "\n".join(line.rstrip() for line in "".join(parts).split("\n"))
    return Redacted(text, {p: name for name, p in placeholders.items()})


def sanitize(source: str) -> str:
    """The masked text only (see ``redact``)."""
    return redact(source).text


_HORIZONTAL_SPACE = re.compile(rb"[ \t]+")
_DIRECTIVE = re.compile(rb"(?m)^[ \t\v\f]*#[^\r\n]*")
_UNSAFE_REUSE = re.compile(rb"\\[ \t\v\f]*(?:\r\n|\r|\n)|%:|\?\?")


def _collapse_spacing(data: bytes, start: int, end: int) -> bytes:
    def replace(match: re.Match[bytes]) -> bytes:
        left, right = start + match.start(), start + match.end()
        at_start = left == 0 or data[left - 1 : left] == b"\n"
        at_end = data[right : right + 1] in {b"", b"\r", b"\n"}
        if at_start or at_end:
            return b""
        return b" "

    return _HORIZONTAL_SPACE.sub(replace, data[start:end])


def normalize_for_reuse(source: str) -> bytes | None:
    """Remove comments and collapse horizontal spacing without moving evidence lines.

    Preserve token separators, literals, preprocessor directives and original identifiers.
    Use the original hash alone when the parser cannot safely identify comments.
    """
    data = source.encode("utf-8")
    if data.startswith(b"\xef\xbb\xbf") or _UNSAFE_REUSE.search(data):
        return None
    root = _PARSER.parse(data).root_node
    if root.has_error:
        return None

    masked = bytearray(data)
    protected: list[tuple[int, int]] = []
    for node in _nodes(root):
        start, end = node.start_byte, node.end_byte
        if node.type == "comment":
            masked[start:end] = re.sub(rb"[^\r\n]", b" ", data[start:end])
        else:
            protected.append((start, end))

    for directive in _DIRECTIVE.finditer(bytes(masked)):
        start, end = directive.span()
        masked[start:end] = data[start:end]
        protected.append((start, end))

    code = bytes(masked)
    parts: list[bytes] = []
    cursor = 0
    for start, end in sorted(protected):
        if start > cursor:
            parts.append(_collapse_spacing(code, cursor, start))
        if end > cursor:
            parts.append(code[max(cursor, start) : end])
            cursor = end
    parts.append(_collapse_spacing(code, cursor, len(code)))
    return b"".join(parts)
