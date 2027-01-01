"""Line-preserving expansion of the student's own ``#define`` macros.

The hard rules read a syntax tree, and a macro can build a banned name from pieces
(``#define LIB std::`` and ``#define ARRANGE sort`` give ``LIB ARRANGE(a, n)``; ``a##b`` pastes
tokens). ``expand`` rewrites every use of a macro that sits on one source line and keeps the
number of lines, so a row of the expanded text is the same row of the original. Preprocessor
lines, string and character literals and comments are never rewritten. A use that spans several
lines, ``#undef`` and conditional definitions are not followed; the code then stays as written.
"""

from __future__ import annotations

import re

from checker.steps import Steps

_TOKEN = re.compile(
    r"""
    "(?:\\.|[^"\\])*"          # string literal
    | '(?:\\.|[^'\\])*'        # character literal
    | //.*                     # line comment
    | /\*.*?\*/                # block comment on one line
    | [A-Za-z_]\w*             # identifier
    | \d[\w.]*                 # number
    | \s+
    | .
    """,
    re.VERBOSE,
)

_LIMIT = 4000  # tokens one source line may grow to; beyond it the line is left as written

Macro = tuple[list[str] | None, list[str]]  # (parameter names or None for object-like, body)


class _TooBig(Exception):
    pass


def tokens_of(text: str) -> list[str]:
    return _TOKEN.findall(text)


def _is_name(token: str) -> bool:
    return token[:1].isalpha() or token[:1] == "_"


def _parse_arguments(tokens: list[str], start: int) -> tuple[list[list[str]], int] | None:
    """Arguments of the call whose ``(`` is at ``start``, and the index of its ``)``."""
    depth = 0
    args: list[list[str]] = [[]]
    for index in range(start, len(tokens)):
        token = tokens[index]
        if token in "([{" and len(token) == 1:
            depth += 1
            if depth == 1:
                continue
        elif token in ")]}" and len(token) == 1:
            depth -= 1
            if depth == 0:
                return [_strip(a) for a in args], index
        elif token == "," and depth == 1:
            args.append([])
            continue
        args[-1].append(token)
    return None


def _strip(tokens: list[str]) -> list[str]:
    start, end = 0, len(tokens)
    while start < end and tokens[start].isspace():
        start += 1
    while end > start and tokens[end - 1].isspace():
        end -= 1
    return tokens[start:end]


def _expand(
    tokens: list[str], macros: dict[str, Macro], disabled: frozenset[str], budget: list[int]
) -> list[str]:
    out: list[str] = []
    index = 0
    while index < len(tokens):
        token = tokens[index]
        macro = macros.get(token) if _is_name(token) and token not in disabled else None
        if macro is None:
            out.append(token)
            index += 1
            continue
        params, body = macro
        end = index
        replacement: list[str]
        if params is None:
            replacement = body
        else:
            probe = index + 1
            while probe < len(tokens) and tokens[probe].isspace():
                probe += 1
            parsed = _parse_arguments(tokens, probe) if probe < len(tokens) else None
            if tokens[probe : probe + 1] != ["("] or parsed is None:
                out.append(token)
                index += 1
                continue
            args, end = parsed
            variadic = bool(params) and params[-1] == "..."
            names = params[:-1] + ["__VA_ARGS__"] if variadic else params
            if variadic and len(args) >= len(names):
                tail = [t for a in args[len(names) - 1 :] for t in (*a, ",")][:-1]
                args = [*args[: len(names) - 1], tail]
            if args == [[]] and not names:
                args = []
            if len(args) != len(names):
                out.append(token)
                index += 1
                continue
            replacement = _substitute(
                body, dict(zip(names, args, strict=True)), macros, disabled, budget
            )
        budget[0] += len(replacement) + 1
        if budget[0] > _LIMIT:
            raise _TooBig
        out += _expand(replacement, macros, disabled | {token}, budget)
        index = end + 1
    return out


def _substitute(
    body: list[str],
    args: dict[str, list[str]],
    macros: dict[str, Macro],
    disabled: frozenset[str],
    budget: list[int],
) -> list[str]:
    """The macro body with its parameters replaced; ``a##b`` joins the neighbouring tokens."""
    pieces = [t for t in body]
    result: list[str] = []
    paste = False
    for position, token in enumerate(pieces):
        if token.isspace():
            if not paste:
                result.append(token)
            continue
        if token == "#" and pieces[position + 1 : position + 2] == ["#"]:
            continue  # first half of ##, handled with the second
        if token == "#" and position > 0 and pieces[position - 1] == "#":
            while result and result[-1].isspace():
                result.pop()
            paste = True
            continue
        if token in args:
            follows_paste = _next_token(pieces, position) == ("#", "#")
            if paste or follows_paste:
                piece = args[token]
            else:
                piece = _expand(args[token], macros, disabled, budget)
        else:
            piece = [token]
        if paste and piece and result:
            result[-1] += piece[0]
            result += piece[1:]
        else:
            result += piece
        paste = False
    return result


def _next_token(pieces: list[str], position: int) -> tuple[str, str] | None:
    rest = [t for t in pieces[position + 1 :] if not t.isspace()]
    return (rest[0], rest[1]) if len(rest) >= 2 else None


def expand(source: str, macros: dict[str, Macro], steps: Steps) -> str:
    """``source`` with every macro use rewritten, line by line.

    Raises ``TooManySteps`` when all lines together grow beyond the budget: a 64 KB file can
    otherwise expand into gigabytes.
    """
    if not macros:
        return source
    lines = source.split("\n")
    in_block = False
    continued = False
    for row, line in enumerate(lines):
        directive = continued or line.lstrip().startswith("#")
        continued = directive and line.rstrip("\r").endswith("\\")
        if directive:
            continue
        if in_block:
            close = line.find("*/")
            if close < 0:
                continue
            head, tail = line[: close + 2], line[close + 2 :]
        else:
            head, tail = "", line
        if "/*" in tail and "*/" not in tail[tail.index("/*") :]:
            in_block = True
        elif in_block:
            in_block = False
        budget = [0]
        try:
            lines[row] = head + "".join(_expand(tokens_of(tail), macros, frozenset(), budget))
        except _TooBig:
            continue
        finally:
            steps.spend(budget[0])
    return "\n".join(lines)
