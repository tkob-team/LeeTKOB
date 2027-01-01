"""Deterministic, syntax-aware rules for ban-list constraints.

A constraint whose text starts with "Do not use" or "Do not call" is a ban list, and every
string in backticks is a banned name. Such a constraint is decided here from the C++ syntax
tree (tree-sitter), never from a raw text search, so comments and string literals never
count. Every other constraint is semantic and is left to the model (``check`` returns None).
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from typing import Literal

import tree_sitter_cpp
from tree_sitter import Language, Node, Parser

from checker.constraint_text import advised_names
from checker.macro_expand import Expansion, Macro, expand, is_name
from checker.overloads import Calls
from checker.preprocess import drop_dead_branches, join_continued_lines
from checker.scopes import Decl, Table, text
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

_IDENTIFIER = re.compile(r"(::)?[A-Za-z_]\w*(::[A-Za-z_]\w*)*")
# Keywords are no identifiers; the rules only know the ones of _KEYWORD_NODES.
_KEYWORDS = frozenset(
    [
        *("alignas", "alignof", "asm", "auto", "bool", "break", "case", "catch", "char", "class"),
        *("const", "const_cast", "constexpr", "continue", "decltype", "default", "delete", "do"),
        *("double", "dynamic_cast", "else", "enum", "explicit", "export", "extern", "false"),
        *("float", "for", "friend", "goto", "if", "inline", "int", "long", "mutable"),
        *("namespace", "new", "noexcept", "nullptr", "operator", "private", "protected"),
        *("public", "register", "reinterpret_cast", "return", "short", "signed", "sizeof"),
        *("static", "static_assert", "static_cast", "struct", "switch", "template", "this"),
        *("thread_local", "throw", "true", "try", "typedef", "typeid", "typename", "union"),
        *("unsigned", "using", "virtual", "void", "volatile", "wchar_t", "while"),
    ]
)
_LOOPS = frozenset({"for_statement", "for_range_loop", "while_statement", "do_statement"})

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
    advised = advised_names(constraint_text)
    try:
        return _decide(source, names, advised, Steps(MAX_STEPS))
    except TooManySteps:
        return RuleResult("unsure", (), "the source needs too many steps to decide")
    except RecursionError:
        return RuleResult("unsure", (), "the source is nested too deeply to decide")


def _decide(source: str, names: list[str], advised: set[str], steps: Steps) -> RuleResult:
    """A certain use of a banned name first, then every reason to leave it to a person."""
    banned = [name for name in names if name not in advised]
    result = _check(source, [name for name in banned if _can_be_checked(name)], steps)
    if result.verdict == "violation":
        return result
    unreadable = [name for name in banned if not _can_be_checked(name)]
    if unreadable:
        listed = ", ".join(f"`{name}`" for name in unreadable)
        return RuleResult("unsure", (), f"cannot check {listed}: not a C++ identifier", "evidence")
    if result.verdict == "unsure" or not advised:
        return result
    allowed = _check(source, [name for name in names if name in advised], steps)
    if allowed.verdict == "violation":
        used = allowed.reason.removeprefix("uses banned ")
        reason = f"uses only {used}, which the constraint allows or recommends"
        return RuleResult("unsure", (), reason, "evidence")
    return result


def _plain(name: str) -> str:
    return name.removesuffix("()").removesuffix("[]").strip()


def _can_be_checked(name: str) -> bool:
    """Whether the rules know how to find ``name``: an identifier or a listed keyword."""
    plain = _plain(name)
    if _IDENTIFIER.fullmatch(plain) is None:
        return False
    return plain in _KEYWORD_NODES or _KEYWORDS.isdisjoint(plain.split("::")) and plain != "std"


def _check(source: str, names: list[str], steps: Steps) -> RuleResult:
    lines = source.split("\n")  # the evidence shows these original lines
    ban = _Ban.from_names(names)
    plain = drop_dead_branches(join_continued_lines(source), steps)
    expansion = expand(plain, steps)
    root = _PARSER.parse(expansion.source.encode("utf-8")).root_node
    table = Table(root, steps)
    uses = Uses(ban.qualified, ban.bare, table, Calls(table, steps, _headers(plain)))
    tally = _Tally()
    _keywords(ban.keywords, table, expansion, tally)
    _names(uses, table, root.has_error, tally)
    naming = _macros_that_name(expansion, ban, opened=_opens_a_library(table))
    hits, found = tally.hits, tally.found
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
    if tally.doubts:
        return RuleResult("unsure", (), tally.doubts[0], "evidence")
    if root.has_error:
        return RuleResult("unsure", (), "the source could not be parsed")
    return RuleResult("pass", (), "no banned name is used")


@dataclass
class _Tally:
    hits: set[int] = field(default_factory=set)  # rows of certain uses
    found: set[str] = field(default_factory=set)  # what they use
    doubts: list[str] = field(default_factory=list)  # why a person has to look

    def hit(self, node: Node, name: str) -> None:
        self.hits.add(node.start_point.row)
        self.found.add(name)


def _names(uses: Uses, table: Table, has_error: bool, tally: _Tally) -> None:
    """Every use of a banned name. An alias counts when something else uses it."""
    waiting: list[tuple[Node, str, list[Decl]]] = []
    used: list[Decl] = []
    for node in table.nodes:
        use = uses.judge(node)
        if use == "library" and has_error and _may_be_own(node, table):
            use = "unsure"  # the tree is not reliable enough to tell them apart
        if use == "unsure":
            tally.doubts.append("the banned name may be the student's own or the library's")
        elif use == "library":
            around = uses.aliases_around(node)
            if around:
                waiting.append((node, uses.name, around))
                continue
            tally.hit(node, uses.name)
            if node.id in uses.through:
                used.append(uses.through[node.id])
    parts: dict[int, list[tuple[Node, str]]] = {}
    for node, name, around in waiting:
        for alias in around:
            parts.setdefault(id(alias), []).append((node, name))
    while used:
        for node, name in parts.pop(id(used.pop()), []):
            tally.hit(node, name)
            if node.id in uses.through:
                used.append(uses.through[node.id])
    if parts:
        tally.doubts.append("an alias that is never used names a banned type")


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


def _keywords(banned: frozenset[str], table: Table, expansion: Expansion, tally: _Tally) -> None:
    """The banned statements and expressions."""
    kinds = {kind: word for word in banned for kind in _KEYWORD_NODES[word]}
    labels: set[str] = set()
    for node in table.nodes:
        word = kinds.get(node.type)
        if word is None and "new" in banned and _names_operator_new(node, table):
            word = "new"
        if word is None:
            continue
        if word == "do" and _is_macro_wrapper(node, expansion):
            tally.doubts.append("a macro uses `do { } while (0)`, which never repeats")
        elif word == "break" and _leaves_a_switch(node, table):
            tally.doubts.append("`break` ends a case of a `switch`")
        else:
            tally.hit(node, word)
            if word == "goto":
                labels.add(text(node.child_by_field_name("label")))
    for node in table.nodes if labels else ():
        if node.type == "labeled_statement":
            label = text(node.child_by_field_name("label"))
            if label in labels:
                tally.hit(node, "goto")


def _is_macro_wrapper(loop: Node, expansion: Expansion) -> bool:
    """``do { ... } while (0)`` written in a macro, to make it one statement."""
    condition = text(loop.child_by_field_name("condition")).strip("() \t\n")
    macros = expansion.uses.get(loop.start_point.row, set())
    return condition in ("0", "false") and any("do" in macro.body for macro in macros)


def _leaves_a_switch(node: Node, table: Table) -> bool:
    above = table.parent(node)
    while above is not None and above.type not in _LOOPS:
        if above.type == "switch_statement":
            return True
        above = table.parent(above)
    return False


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
            parts = tuple(p for p in _plain(raw).split("::") if p)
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
