"""Deterministic, syntax-aware rules for ban-list constraints.

A constraint whose text starts with "Do not use" or "Do not call" is a ban list, and every
string in backticks is a banned name. Such a constraint is decided here from the C++ syntax
tree (tree-sitter), never from a raw text search, so comments and string literals never
count. Every other constraint is semantic and is left to the model (``check`` returns None).
"""

from __future__ import annotations

import re
from dataclasses import dataclass
from typing import Literal

import tree_sitter_cpp
from tree_sitter import Language, Node, Parser

from checker.macro_expand import Expansion, Macro, expand, is_name
from checker.overloads import Calls
from checker.preprocess import drop_dead_branches, join_continued_lines
from checker.scopes import Table, text
from checker.steps import Steps, TooManySteps
from checker.usage import Uses

Verdict = Literal["pass", "violation", "unsure"]

# Steps one check may spend on `#if` conditions, on tokens that macros produce and on name lookup.
# It stops a source that would never end or grow into gigabytes (T191).
MAX_STEPS = 500_000

_BAN_PREFIXES = ("Do not use", "Do not call")
_BACKTICK = re.compile(r"`([^`]+)`")

# Banned keywords are matched as real statements or expressions, never as text.
_KEYWORD_NODES: dict[str, frozenset[str]] = {
    "for": frozenset({"for_statement", "for_range_loop"}),
    "while": frozenset({"while_statement"}),
    "do": frozenset({"do_statement"}),
    "goto": frozenset({"goto_statement"}),
    "switch": frozenset({"switch_statement"}),
    "break": frozenset({"break_statement"}),
    "continue": frozenset({"continue_statement"}),
    "new": frozenset({"new_expression"}),
    "delete": frozenset({"delete_expression"}),
}

# `operator new` and `operator new[]` named in a call or an address: the allocation function.
_OPERATOR_NEW = re.compile(r"operator\s+new(\s*\[\s*\])?")

_INCLUDE = re.compile(r"^[ \t]*#[ \t]*include[ \t]*[<\"]([^>\"\n]+)[>\"]", re.MULTILINE)

_PARSER = Parser(Language(tree_sitter_cpp.language()))


@dataclass(frozen=True)
class Evidence:
    """One 1-based source line and its original text."""

    line: int
    text: str


@dataclass(frozen=True)
class RuleResult:
    verdict: Verdict
    evidence: tuple[Evidence, ...]
    reason: str
    # For unsure only: model, schema, timeout, evidence or cost_cap (findings.unsure_cause).
    unsure_cause: str | None = None


def banned_names(constraint_text: str) -> list[str] | None:
    """Banned names of a ban-list constraint, or None for a semantic constraint."""
    if not constraint_text.lstrip().startswith(_BAN_PREFIXES):
        return None
    names = [name.strip() for name in _BACKTICK.findall(constraint_text)]
    return [name for name in names if name] or None


def check(source: str, constraint_text: str) -> RuleResult | None:
    """Decide a ban-list constraint for one C++ source, or return None if it is semantic."""
    names = banned_names(constraint_text)
    if names is None:
        return None
    try:
        return _check(source, names, Steps(MAX_STEPS))
    except TooManySteps:
        return RuleResult("unsure", (), "the source needs too many steps to decide")


def _check(source: str, names: list[str], steps: Steps) -> RuleResult:
    lines = source.split("\n")  # the evidence shows these original lines
    ban = _Ban.from_names(names)
    plain = drop_dead_branches(join_continued_lines(source), steps)
    expansion = expand(plain, steps)
    root = _PARSER.parse(expansion.source.encode("utf-8")).root_node
    table = Table(root, steps)
    uses = Uses(ban.qualified, ban.bare, table, Calls(table, steps, _headers(plain)))
    hits, found = _keywords(ban.keywords, table)
    doubtful = False
    for node in table.nodes:
        use = uses.judge(node)
        if use == "library" and root.has_error and _may_be_own(node, table):
            use = "unsure"  # the tree is not reliable enough to tell them apart
        if use == "library":
            hits.add(node.start_point.row)
        elif use == "unsure":
            doubtful = True
    found |= uses.found
    naming = _macros_that_name(expansion, ban, opened=_opens_a_library(table))
    if hits:
        for row in list(hits):
            # A macro is part of the evidence when it is used on the line and names the item.
            for macro in expansion.uses.get(row, set()) & naming:
                hits.add(macro.row)
                found.add(macro.name)
        evidence = tuple(
            Evidence(row + 1, lines[row].rstrip("\r")) for row in sorted(hits) if row < len(lines)
        )
        listed = ", ".join(f"`{name}`" for name in sorted(found))
        return RuleResult("violation", evidence, f"uses banned {listed}")
    if expansion.alternatives & naming:
        return RuleResult("unsure", (), "a macro may stand for a banned name", "evidence")
    if doubtful:
        reason = "the banned name may be the student's own or the library's"
        return RuleResult("unsure", (), reason, "evidence")
    if root.has_error:
        return RuleResult("unsure", (), "the source could not be parsed")
    return RuleResult("pass", (), "no banned name is used")


def _headers(source: str) -> frozenset[str]:
    return frozenset(_INCLUDE.findall(source))


def _may_be_own(node: Node, table: Table) -> bool:
    return node.type != "qualified_identifier" and text(node) in table.by_name


def _opens_a_library(table: Table) -> bool:
    scopes = (table.root, *table.scope_of.values())
    return any(
        parts[:1] == ("std",)
        for scope in scopes
        for parts in (
            *(target for _, target in scope.directives),
            *(d.parts for decls in scope.decls.values() for d in decls if d.kind == "using"),
        )
    )


def _keywords(banned: frozenset[str], table: Table) -> tuple[set[int], set[str]]:
    """Rows and names of the banned statements and expressions."""
    hits: set[int] = set()
    found: set[str] = set()
    kinds = {kind: word for word in banned for kind in _KEYWORD_NODES[word]}
    labels: set[str] = set()
    for node in table.nodes:
        word = kinds.get(node.type)
        if word is None and "new" in banned and _names_operator_new(node, table):
            word = "new"
        if word is None:
            continue
        hits.add(node.start_point.row)
        found.add(word)
        if word == "goto":
            labels.add(text(node.child_by_field_name("label")))
    if labels:
        hits |= {
            node.start_point.row
            for node in table.nodes
            if node.type == "labeled_statement"
            and text(node.child_by_field_name("label")) in labels
        }
    return hits, found


def _names_operator_new(node: Node, table: Table) -> bool:
    """``operator new(4)``; after a cast it is read as a qualified name `operator`/`new`."""
    if node.type not in ("operator_name", "qualified_identifier"):
        return False
    if _OPERATOR_NEW.fullmatch(text(node)) is None:
        return False
    return node.type == "qualified_identifier" or not _declares_function(node, table)


def _macros_that_name(expansion: Expansion, ban: _Ban, *, opened: bool) -> set[Macro]:
    """Macros whose own text names a banned item, directly or through another such macro.

    ``sort`` alone names ``std::sort`` only when some using-directive ``opened`` a namespace.
    """
    users: dict[str, set[Macro]] = {}
    naming: list[Macro] = []
    for macro in expansion.macros:
        words = [text for text in macro.body if text != " "]
        for word in words:
            if is_name(word):
                users.setdefault(word, set()).add(macro)
        if any(ban.named_at(words, index, opened=opened) for index in range(len(words))):
            naming.append(macro)
    found = set(naming)
    while naming:
        for user in users.get(naming.pop().name, set()) - found:
            found.add(user)
            naming.append(user)
    return found


@dataclass(frozen=True)
class _Ban:
    keywords: frozenset[str]
    qualified: tuple[tuple[str, ...], ...]  # e.g. ("std", "sort")
    bare: frozenset[str]  # names written without a namespace, e.g. "qsort", "rbegin"

    @staticmethod
    def from_names(names: list[str]) -> _Ban:
        keywords: set[str] = set()
        qualified: list[tuple[str, ...]] = []
        bare: set[str] = set()
        for raw in names:
            name = raw.removesuffix("()").removesuffix("[]").strip()
            parts = tuple(p for p in name.split("::") if p)
            if not parts:
                continue
            if len(parts) == 1 and parts[0] in _KEYWORD_NODES:
                keywords.add(parts[0])
            elif len(parts) == 1:
                bare.add(parts[0])
            else:
                qualified.append(parts)
        return _Ban(frozenset(keywords), tuple(qualified), frozenset(bare))

    def named_at(self, words: list[str], index: int, *, opened: bool) -> bool:
        """Whether the token list ``words`` names a banned item at ``index``."""
        word = words[index]
        if word in self.keywords:
            return True
        if word not in self.bare and all(path[-1] != word for path in self.qualified):
            return False
        scope: tuple[str, ...] = ()
        at = index
        while at >= 2 and words[at - 1] == "::" and is_name(words[at - 2]):
            scope = (words[at - 2], *scope)
            at -= 2
        if word in self.bare and scope in ((), ("std",)):
            return True
        return any(
            path[-1] == word and path[len(path) - 1 - len(scope) : -1] == scope
            for path in self.qualified
            if len(scope) < len(path) and (opened or len(scope) == len(path) - 1)
        )


def _declares_function(name: Node, table: Table) -> bool:
    """True when ``name`` is the name of a function being declared or defined, not used."""
    node = table.parent(name)
    while node is not None and node.type.endswith("_declarator"):
        node = table.parent(node)
    return node is not None and node.type in (
        "function_definition",
        "declaration",
        "field_declaration",
    )
