"""Expansion of the student's own ``#define`` macros over a whole file, in source order.

The hard rules read a syntax tree, and a macro can build a banned name from pieces
(``#define LIB std::`` and ``#define ARRANGE sort`` give ``LIB ARRANGE(a, n)``; ``a##b`` pastes
tokens), rename the student's own function, or print its argument (``#x``). ``expand`` reads
``#define`` and ``#undef`` where they stand, follows a use over several lines and rescans as the
preprocessor does. Directive lines become blank. The number of lines never changes, and a token
written as a macro argument stays on its own line, so a row of the result is a row of the source.
"""

from __future__ import annotations

import re
from collections.abc import Iterable
from dataclasses import dataclass, field

from checker.steps import Steps

# An unterminated comment or raw string takes the rest of the file: searching its end again from
# every later start would take quadratic time.
_TOKEN = re.compile(
    r"""
    (?:u8|[uUL])?R"(?P<d>[^()\\\s]{0,16})\((?:.*?\)(?P=d)"|.*)   # raw string
    | (?:u8|[uUL])?"(?:\\.|[^"\\\n])*"
    | (?:u8|[uUL])?'(?:\\.|[^'\\\n])*'
    | //[^\n]*
    | /\*(?:.*?\*/|.*)
    | [A-Za-z_]\w*
    | \.?\d(?:[eEpP][+-]|'(?=\w)|[\w.])*
    | \n
    | [^\S\n]+
    | \#\# | ::
    | .
    """,
    re.VERBOSE | re.DOTALL,
)
_DEFINE = re.compile(r"\s*([A-Za-z_]\w*)(\([^)]*\))?(.*)$", re.DOTALL)
_DIRECTIVE = re.compile(r"\s*([A-Za-z_]+)(.*)$", re.DOTALL)
_UNDEF = re.compile(r"\s*([A-Za-z_]\w*)")


@dataclass(frozen=True, eq=False)
class Macro:
    name: str
    row: int
    params: tuple[str, ...] | None  # None for an object-like macro
    variadic: str | None  # the name that receives the extra arguments
    body: tuple[str, ...]  # every run of white space and comments is one " "


@dataclass
class Expansion:
    source: str
    macros: list[Macro] = field(default_factory=list)  # every definition, also of the same name
    uses: dict[int, set[Macro]] = field(default_factory=dict)  # row -> macros expanded there
    # Other definitions of a used name, from `#if` branches that could not be decided.
    alternatives: set[Macro] = field(default_factory=set)


@dataclass(frozen=True)
class _Token:
    text: str
    row: int
    hidden: frozenset[str] = frozenset()  # macros this token came from: not expanded again


def is_name(text: str) -> bool:
    return (text[:1].isalpha() or text[:1] == "_") and text[-1:] not in "\"'"


def _is_space(text: str) -> bool:
    return text.isspace() or text.startswith(("//", "/*"))


def _trim(tokens: list[_Token]) -> list[_Token]:
    start, end = 0, len(tokens)
    while start < end and tokens[start].text == " ":
        start += 1
    while end > start and tokens[end - 1].text == " ":
        end -= 1
    return tokens[start:end]


def _bind(macro: Macro, args: list[list[_Token]]) -> dict[str, list[_Token]] | None:
    """The argument of every parameter, or None when their number is wrong."""
    params = macro.params or ()
    if args == [[]] and not params:
        args = []
    bound: dict[str, list[_Token]] = {}
    if macro.variadic is not None:
        tail: list[_Token] = []
        for index, arg in enumerate(args[len(params) :]):
            tail += [_Token(",", arg[0].row if arg else 0)] * (index > 0) + arg
        bound[macro.variadic] = tail
        args = args[: len(params)] + [[]] * (len(params) - len(args))
    elif len(args) != len(params):
        return None
    bound.update(zip(params, args, strict=True))
    return bound


class _Source:
    """The tokens of the file, read once from the front."""

    def __init__(self, text: str) -> None:
        self.tokens = [match.group(0) for match in _TOKEN.finditer(text)]
        self.at = 0
        self.row = 0

    def more(self) -> bool:
        return self.at < len(self.tokens)

    def take(self) -> _Token:
        token = _Token(self.tokens[self.at], self.row)
        self.at += 1
        self.row += token.text.count("\n")
        return token


class _Stream:
    """Tokens waiting to be read: what a macro produced first, then the file behind its use."""

    def __init__(self, tokens: Iterable[_Token], source: _Source | None) -> None:
        self.front = list(tokens)[::-1]
        self.source = source

    def take(self) -> _Token | None:
        if self.front:
            return self.front.pop()
        if self.source is not None and self.source.more():
            return self.source.take()
        return None

    def push(self, tokens: list[_Token]) -> None:
        self.front.extend(reversed(tokens))


class _Expander:
    def __init__(self, steps: Steps) -> None:
        self.macros: dict[str, list[Macro]] = {}  # the last one counts, the others may
        self.used: set[Macro] = set()
        self.steps = steps

    def arguments(self, macro: Macro, stream: _Stream) -> dict[str, list[_Token]] | None:
        """Read ``( ... )`` for the parameters; the stream stays as it was when this is no call."""
        source = stream.source
        mark = (source.at, source.row) if source is not None else (0, 0)
        taken: list[_Token] = []  # from the front of the stream
        args: list[list[_Token]] = [[]]
        depth = 0
        while True:
            inside = bool(stream.front)
            token = stream.take()
            if token is None:
                break
            if inside:
                taken.append(token)
            self.steps.spend()
            text = token.text
            if depth == 0 and _is_space(text):
                continue
            if depth == 0 and text != "(":
                break
            if text == "(":
                depth += 1
                if depth == 1:
                    continue
            elif text == ")":
                depth -= 1
                if depth == 0:
                    bound = _bind(macro, [_trim(arg) for arg in args])
                    if bound is None:
                        break
                    return bound
            elif text == "," and depth == 1:
                args.append([])
                continue
            args[-1].append(_Token(" ", token.row) if _is_space(text) else token)
        stream.push(taken)
        if source is not None:
            source.at, source.row = mark
        return None

    def expand(self, tokens: list[_Token]) -> list[_Token]:
        """Expand an argument on its own, before it takes the place of its parameter."""
        return self.run(_Stream(tokens, None))

    def run(self, stream: _Stream) -> list[_Token]:
        """Everything the tokens in front of the file become."""
        out: list[_Token] = []
        while stream.front:
            token = stream.front.pop()
            if not self.replace(token, stream):
                out.append(token)
        return out

    def replace(self, token: _Token, stream: _Stream) -> bool:
        """Put the replacement of one macro use in front of the stream."""
        if token.text not in self.macros or token.text in token.hidden:
            return False
        macro = self.macros[token.text][-1]
        bound: dict[str, list[_Token]] = {}
        if macro.params is not None:
            read = self.arguments(macro, stream)
            if read is None:
                return False
            bound = read
        self.used.add(macro)
        body = self.substitute(macro, bound, token.row)
        self.steps.spend(len(body) + 1)
        hidden = token.hidden | {macro.name}
        space = _Token(" ", token.row)
        inner = [_Token(t.text, t.row, t.hidden | hidden) for t in body]
        stream.push([space, *inner, space])
        return True

    def substitute(self, macro: Macro, bound: dict[str, list[_Token]], row: int) -> list[_Token]:
        """The body with its parameters replaced; ``a##b`` joins the neighbouring tokens."""
        out: list[_Token] = []
        paste = False
        words = [text for text in macro.body if text != " "]
        index = -1
        for text in macro.body:
            if text == " ":
                if not paste:
                    out.append(_Token(" ", row))
                continue
            index += 1
            if text == "##":
                while out and out[-1].text == " ":
                    out.pop()
                paste = True
                continue
            after = words[index + 1] if index + 1 < len(words) else ""
            if text == "#" and after in bound:
                continue  # the parameter that follows becomes a string
            if text not in bound:
                piece = [_Token(text, row)]
            elif index > 0 and words[index - 1] == "#":
                piece = [_Token('"s"', row)]
            elif paste or after == "##":
                piece = bound[text]
            else:
                piece = self.expand(bound[text])
            self.steps.spend(len(piece))
            if paste and out:
                if not piece and out[-1].text == ",":
                    out.pop()  # `, ## __VA_ARGS__` without extra arguments
                elif piece and out[-1].text != ",":
                    left, first = out.pop(), piece[0]
                    joined = _Token(left.text + first.text, left.row, left.hidden & first.hidden)
                    piece = [joined, *piece[1:]]
            paste = False
            out += piece
        return out


def expand(text: str, steps: Steps) -> Expansion:
    """``text`` with every use of its own macros written out.

    Raises ``TooManySteps`` when the result would grow beyond the budget.
    """
    result = Expansion(text)
    if "#" not in text:
        return result
    expander = _Expander(steps)
    source = _Source(text)
    out: list[str] = []
    line_start = True
    while source.more():
        token = source.take()
        if token.text == "#" and line_start:
            line: list[str] = []
            while source.more() and source.tokens[source.at] != "\n":
                line.append(source.take().text)
            _directive("".join(line), token.row, expander, result)
            out.append("\n" * (source.row - token.row))
            continue
        if token.text == "\n":
            line_start = True
        elif not _is_space(token.text):
            line_start = False
        if token.text not in expander.macros:
            out.append(token.text)
            continue
        expander.used = set()
        produced = expander.run(_Stream([token], source))
        row = token.row
        for item in produced:
            if item.row > row:
                out.append("\n" * (item.row - row))
                row = item.row
            out.append(item.text)
        out.append("\n" * (source.row - row))
        for macro in expander.used:
            result.alternatives.update(expander.macros[macro.name][:-1])
        if expander.used:
            for spanned in range(token.row, source.row + 1):
                result.uses.setdefault(spanned, set()).update(expander.used)
    result.source = "".join(out)
    return result


def _directive(text: str, row: int, expander: _Expander, result: Expansion) -> None:
    match = _DIRECTIVE.match(text)
    if match is None:
        return
    kind, rest = match.groups()
    if kind == "define":
        macro = _parse_define(rest, row)
        if macro is not None:
            # A second definition without #undef is only valid C++ in another `#if` branch.
            expander.macros.setdefault(macro.name, []).append(macro)
            result.macros.append(macro)
    elif kind == "undef":
        name = _UNDEF.match(rest)
        if name is not None:
            expander.macros.pop(name.group(1), None)


def _parse_define(text: str, row: int) -> Macro | None:
    match = _DEFINE.match(text)
    if match is None:
        return None
    name, raw, rest = match.groups()
    params: tuple[str, ...] | None = None
    variadic = None
    if raw is not None:
        names = [p.strip() for p in raw[1:-1].split(",") if p.strip()]
        if names and names[-1].endswith("..."):
            variadic = names.pop()[:-3].strip() or "__VA_ARGS__"
        params = tuple(names)
    body: list[str] = []
    for token in _TOKEN.finditer(rest):
        piece = " " if _is_space(token.group(0)) else token.group(0)
        if piece != " " or (body and body[-1] != " "):
            body.append(piece)
    if body and body[-1] == " ":
        body.pop()
    return Macro(name, row, params, variadic, tuple(body))
