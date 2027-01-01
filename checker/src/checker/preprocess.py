"""Two steps of the C++ preprocessor that the hard rules apply before they read the code.

``join_continued_lines`` is translation phase 2: a backslash before a line break joins the two
lines, so ``std::so\\`` followed by ``rt(...)`` is the name ``std::sort``.

``drop_dead_branches`` blanks the lines of ``#if`` groups that cannot be compiled, as far as
the file itself decides it: ``#if 0``, ``#ifdef NAME`` when the file never defines NAME, a
``#define`` read in order, simple integer conditions. A condition that depends on something
outside the file stays undecided and both branches are kept, so code is never dropped on a
guess. That includes names a standard header may define (``INT_MAX``, ``EOF``, anything that
starts with an underscore); the judge compiles with no ``-D`` option, so a name that is not
in the file and not from a header is undefined. A header macro this module does not know
would be read as undefined: that direction hides code, so the list below errs on the long
side.

Both steps keep the number of lines: the rows of the evidence stay the rows of the source.
"""

from __future__ import annotations

import re
from dataclasses import dataclass

from checker.steps import Steps

_CONTINUATION = re.compile(r"\\[ \t]*\r?$")
_DIRECTIVE = re.compile(r"^[ \t]*#[ \t]*([A-Za-z_]+)(.*)$", re.DOTALL)
_TOKEN = re.compile(
    r"\s*(?:(0[xX][0-9A-Fa-f]+|\d+)[uUlL]*|([A-Za-z_]\w*)|(&&|\|\||==|!=|<=|>=|<<|>>|[-+*/%<>!()~?:]))"
)

# Defined by the standard headers a student file may include, or by the compiler.
_HEADER_MACROS = frozenset(
    {
        "EOF", "NULL", "RAND_MAX", "CLOCKS_PER_SEC", "BUFSIZ", "EXIT_SUCCESS", "EXIT_FAILURE",
        "CHAR_BIT", "M_PI", "M_E", "INFINITY", "NAN", "HUGE_VAL", "assert", "errno", "stdin",
        "stdout", "stderr", "offsetof", "PATH_MAX", "SEEK_SET", "SEEK_END", "SEEK_CUR",
        "FILENAME_MAX", "TMP_MAX", "L_tmpnam", "WEOF", "MB_LEN_MAX", "linux", "unix",
    }
)  # fmt: skip
_HEADER_PATTERN = re.compile(
    r"_.*|[A-Z0-9]+_(MAX|MIN|BITS|EPSILON|DIG|DECIMAL_DIG|RADIX|ROUNDS|MANT_DIG)"
    r"|(SIG|SA|O|S|E|FE|LC|FP|PRI|SCN|INT\d*)_.*"
)


def join_continued_lines(source: str) -> str:
    """Join lines that end in a backslash; the joined text keeps the first row, blanks follow."""
    lines = source.split("\n")
    out: list[str] = []
    row = 0
    while row < len(lines):
        current = lines[row]
        joined = 0
        while row + 1 < len(lines):
            match = _CONTINUATION.search(current)
            if match is None:
                break
            current = current[: match.start()] + lines[row + 1]
            row += 1
            joined += 1
        out.append(current)
        out.extend([""] * joined)
        row += 1
    return "\n".join(out)


def _is_header_macro(name: str) -> bool:
    return name in _HEADER_MACROS or _HEADER_PATTERN.fullmatch(name) is not None


def _directives(lines: list[str]) -> dict[int, tuple[str, str]]:
    """Rows that start a preprocessor directive outside comments and literals."""
    found: dict[int, tuple[str, str]] = {}
    state = "code"  # code, block, raw, string, char
    raw_end = ""
    for row, line in enumerate(lines):
        if state == "code":
            match = _DIRECTIVE.match(line)
            if match is not None:
                found[row] = (match.group(1), match.group(2))
        column = 0
        while column < len(line):
            two = line[column : column + 2]
            char = line[column]
            if state == "block":
                if two == "*/":
                    state = "code"
                    column += 1
            elif state == "raw":
                if line.startswith(raw_end, column):
                    state = "code"
                    column += len(raw_end) - 1
            elif state in ("string", "char"):
                if char == "\\":
                    column += 1
                elif char == ('"' if state == "string" else "'"):
                    state = "code"
            elif two == "//":
                break
            elif two == "/*":
                state = "block"
                column += 1
            elif char == '"':
                prefix = line[max(0, column - 1) : column]
                raw = re.match(r'"([^()\\ \t]{0,16})\(', line[column:]) if prefix == "R" else None
                if raw is not None:
                    state = "raw"
                    raw_end = ")" + raw.group(1) + '"'
                    column += len(raw.group(0)) - 1
                else:
                    state = "string"
            elif char == "'":
                state = "char"
            column += 1
        if state in ("string", "char"):
            state = "code"  # an unterminated literal ends with its line
    return found


def _strip_comments(text: str) -> str:
    text = re.sub(r"/\*.*?\*/", " ", text)
    return text.split("//", 1)[0].strip()


@dataclass
class _Frame:
    parent_active: bool
    taken: bool = False
    unknown: bool = False
    current: bool = False


class _Unknown(Exception):
    """The condition depends on something this file does not decide."""


class _Evaluator:
    def __init__(
        self, defined: dict[str, str | None], maybe: set[str], text: str, steps: Steps
    ) -> None:
        self._steps = steps
        self._defined = defined
        self._maybe = maybe
        self._tokens: list[str] = []
        position = 0
        text = text.strip()
        while position < len(text):
            match = _TOKEN.match(text, position)
            if match is None or match.end() == position:
                raise _Unknown
            self._tokens.append(match.group(0).strip())
            position = match.end()
        self._at = 0
        self._depth = 0

    def run(self) -> bool:
        value = self._or()
        if self._at != len(self._tokens):
            raise _Unknown
        return value != 0

    def _peek(self) -> str:
        return self._tokens[self._at] if self._at < len(self._tokens) else ""

    def _take(self) -> str:
        token = self._peek()
        self._at += 1
        return token

    # The value is an int, or None when it cannot be known; None only wins where C would
    # still need the value.
    def _or(self) -> int | None:
        left = self._and()
        while self._peek() == "||":
            self._take()
            right = self._and()
            left = 1 if left or right else (None if left is None or right is None else 0)
        return left

    def _and(self) -> int | None:
        left = self._cmp()
        while self._peek() == "&&":
            self._take()
            right = self._cmp()
            both_known = left is not None and right is not None
            left = 0 if left == 0 or right == 0 else (1 if both_known else None)
        return left

    def _cmp(self) -> int | None:
        left = self._sum()
        while self._peek() in ("==", "!=", "<", ">", "<=", ">="):
            op = self._take()
            right = self._sum()
            if left is None or right is None:
                left = None
                continue
            left = int(
                {
                    "==": left == right,
                    "!=": left != right,
                    "<": left < right,
                    ">": left > right,
                    "<=": left <= right,
                    ">=": left >= right,
                }[op]
            )
        return left

    def _sum(self) -> int | None:
        left = self._product()
        while self._peek() in ("+", "-"):
            op = self._take()
            right = self._product()
            left = (
                None
                if left is None or right is None
                else left + right
                if op == "+"
                else left - right
            )
        return left

    def _product(self) -> int | None:
        left = self._unary()
        while self._peek() in ("*", "/", "%"):
            op = self._take()
            right = self._unary()
            if left is None or right is None or (op != "*" and right == 0):
                left = None
            elif op == "*":
                left = left * right
            elif op == "/":
                left = int(left / right)
            else:
                left = left - right * int(left / right)
        return left

    def _unary(self) -> int | None:
        token = self._peek()
        if token == "!":
            self._take()
            value = self._unary()
            return None if value is None else int(value == 0)
        if token == "-":
            self._take()
            value = self._unary()
            return None if value is None else -value
        if token == "(":
            self._take()
            value = self._or()
            if self._take() != ")":
                raise _Unknown
            return value
        return self._atom()

    def _atom(self) -> int | None:
        self._steps.spend()  # macros that repeat each other grow exponentially when written out
        token = self._take()
        if re.fullmatch(r"0[xX][0-9A-Fa-f]+", token):
            return int(token, 16)
        if token.isdigit():
            return int(token)
        if token == "defined":
            if self._peek() == "(":
                self._take()
                name = self._take()
                if self._take() != ")":
                    raise _Unknown
            else:
                name = self._take()
            return self._is_defined(name)
        if re.fullmatch(r"[A-Za-z_]\w*", token):
            if self._peek() == "(":
                raise _Unknown  # a function-like macro or a call: not decided here
            return self._value(token)
        raise _Unknown

    def _is_defined(self, name: str) -> int | None:
        if name in self._maybe or (name not in self._defined and _is_header_macro(name)):
            return None
        return int(name in self._defined)

    def _value(self, name: str) -> int | None:
        if name == "true":
            return 1
        if name == "false":
            return 0
        if name in self._maybe or (name not in self._defined and _is_header_macro(name)):
            return None
        if name not in self._defined:
            return 0
        body = self._defined[name]
        if body is None or self._depth > 8:
            return None
        self._depth += 1
        try:
            inner = _Evaluator(self._defined, self._maybe, body, self._steps)
            inner._depth = self._depth
            if not inner._tokens:
                return None
            value = inner._or()
            return value if inner._at == len(inner._tokens) else None
        except _Unknown:
            return None
        finally:
            self._depth -= 1


def _decide(
    kind: str, rest: str, defined: dict[str, str | None], maybe: set[str], steps: Steps
) -> bool | None:
    text = _strip_comments(rest)
    try:
        if kind in ("ifdef", "ifndef", "elifdef", "elifndef"):
            match = re.match(r"[A-Za-z_]\w*", text)
            if match is None:
                return None
            name = match.group(0)
            if name in maybe or (name not in defined and _is_header_macro(name)):
                return None
            result = name in defined
            return result if kind in ("ifdef", "elifdef") else not result
        if not text:
            return None
        evaluator = _Evaluator(defined, maybe, text, steps)
        value = evaluator._or()
        if evaluator._at != len(evaluator._tokens):
            return None
        return None if value is None else value != 0
    except _Unknown:
        return None


def drop_dead_branches(source: str, steps: Steps) -> str:
    """Blank the lines of preprocessor branches that this file never compiles.

    Raises ``TooManySteps`` when the conditions cost more than the budget.
    """
    lines = source.split("\n")
    directives = _directives(lines)
    if not any(name in ("if", "ifdef", "ifndef") for name, _ in directives.values()):
        return source
    defined: dict[str, str | None] = {}
    maybe: set[str] = set()
    stack: list[_Frame] = []
    out: list[str] = []

    def active() -> bool:
        return stack[-1].current if stack else True

    def enter(frame: _Frame, condition: bool | None) -> None:
        if not frame.parent_active or frame.taken:
            frame.current = False
        elif condition is None:
            frame.current = True
            frame.unknown = True
        elif condition:
            frame.current = True
            frame.taken = True
        else:
            frame.current = False

    for row, line in enumerate(lines):
        directive = directives.get(row)
        if directive is None:
            out.append(line if active() else "")
            continue
        name, rest = directive
        if name in ("if", "ifdef", "ifndef"):
            frame = _Frame(parent_active=active())
            decided = _decide(name, rest, defined, maybe, steps) if frame.parent_active else None
            enter(frame, decided)
            out.append(line if frame.parent_active else "")
            stack.append(frame)
        elif name in ("elif", "elifdef", "elifndef", "else", "endif") and stack:
            frame = stack[-1]
            if name == "endif":
                stack.pop()
            elif name == "else":
                enter(frame, True)
            else:
                live = frame.parent_active
                enter(frame, _decide(name, rest, defined, maybe, steps) if live else None)
            out.append(line if frame.parent_active else "")
        elif not active():
            out.append("")
        else:
            out.append(line)
            if name == "define":
                _define(rest, defined, maybe, any(f.unknown for f in stack))
            elif name == "undef":
                match = re.match(r"\s*([A-Za-z_]\w*)", rest)
                if match is not None:
                    if any(f.unknown for f in stack):
                        maybe.add(match.group(1))
                    else:
                        defined.pop(match.group(1), None)
                        maybe.discard(match.group(1))
    return "\n".join(out)


def _define(rest: str, defined: dict[str, str | None], maybe: set[str], uncertain: bool) -> None:
    match = re.match(r"\s*([A-Za-z_]\w*)(\()?(.*)$", rest, re.DOTALL)
    if match is None:
        return
    name = match.group(1)
    if uncertain:
        maybe.add(name)
        return
    maybe.discard(name)
    defined[name] = None if match.group(2) else _strip_comments(match.group(3))
