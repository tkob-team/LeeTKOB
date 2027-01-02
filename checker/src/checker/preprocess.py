"""Two steps of the C++ preprocessor that the hard rules apply before they read the code.

``join_continued_lines`` is translation phase 2: a backslash before a line break joins the two
lines, so ``std::so\\`` followed by ``rt(...)`` is the name ``std::sort``.

``drop_dead_branches`` blanks the lines of ``#if`` groups that cannot be compiled, as far as
the file itself decides it: ``#if 0``, ``#ifdef NAME`` when the file never defines NAME, a
``#define`` read in order, integer conditions, and what ``g++ -std=c++17`` on Linux defines or never
defines by itself (``__cplusplus``, ``_WIN32``). A condition that depends on something else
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
    r"\s*(?:((?:0[xX][0-9A-Fa-f']+|0[bB][01']+|\d[\d']*)[uUlLzZ]*|'[^'\\]')|([A-Za-z_]\w*)"
    r"|(&&|\|\||==|!=|<=|>=|<<|>>|[-+*/%<>!()~?:&|^]))"
)
_ALTERNATIVE = {"and": "&&", "or": "||", "not": "!", "not_eq": "!=", "bitand": "&", "bitor": "|",
                "xor": "^", "compl": "~"}  # fmt: skip


def _words(text: str) -> frozenset[str]:
    return frozenset(text.split())


# Defined by the standard headers a student file may include, or by the compiler.
_HEADER_MACROS = frozenset(
    {
        "EOF", "NULL", "RAND_MAX", "CLOCKS_PER_SEC", "BUFSIZ", "EXIT_SUCCESS", "EXIT_FAILURE",
        "CHAR_BIT", "M_PI", "M_E", "INFINITY", "NAN", "HUGE_VAL", "assert", "errno", "stdin",
        "stdout", "stderr", "offsetof", "PATH_MAX", "SEEK_SET", "SEEK_END", "SEEK_CUR",
        "FILENAME_MAX", "TMP_MAX", "L_tmpnam", "WEOF", "MB_LEN_MAX",
    }
)  # fmt: skip
_HEADER_PATTERN = re.compile(
    r"_.*|[A-Z0-9]+_(MAX|MIN|BITS|EPSILON|DIG|DECIMAL_DIG|RADIX|ROUNDS|MANT_DIG)"
    r"|(SIG|SA|O|S|E|FE|LC|FP|PRI|SCN|INT\d*)_.*"
)

GCC_MAJOR = "14"  # the compiler of sandbox/Dockerfile; a test keeps the two together
# What that compiler predefines: a value, or None when only "defined" is certain.
_PREDEFINED: dict[str, str | None] = {
    "__cplusplus": "201703", "__GNUC__": GCC_MAJOR, "__GNUG__": GCC_MAJOR,
    "__GNUC_MINOR__": None, "__GNUC_PATCHLEVEL__": None, "__VERSION__": None,
    "__linux__": "1", "__linux": "1", "__gnu_linux__": "1", "__unix__": "1", "__unix": "1",
    "__STRICT_ANSI__": "1", "__STDC__": "1", "__STDC_HOSTED__": "1", "__ELF__": "1",
    "__CHAR_BIT__": "8", "__EXCEPTIONS": "1", "__GXX_RTTI": "1",
}  # fmt: skip
# Never defined there: other compilers and systems, debug switches, and the names `linux` and
# `unix`, which GCC leaves out in the strict mode of -std=c++17.
_NEVER_DEFINED = re.compile(
    r"_WIN32|_WIN64|__WIN32__|__WINNT__?|_WIN32_WINNT|_MSC_\w+|_MSVC_LANG|__MINGW\w*|__CYGWIN__"
    r"|__clang\w*|__llvm__|_LIBCPP\w*|__APPLE__|__APPLE_CC__|__MACH__|TARGET_OS_\w*|__ANDROID__"
    r"|__EMSCRIPTEN__|__INTEL_COMPILER|__ICC|__BORLANDC__|__TURBOC__|__FreeBSD__|__OpenBSD__"
    r"|__NetBSD__|__sun|_DEBUG|__DEBUG(__)?|_LOCAL|__LOCAL(__)?|_ONLINE_JUDGE|__INTELLISENSE__"
    r"|__CUDACC__|__NVCC__|linux|unix"
)
# Language features of C++17 and of later standards; any other `__cpp_` name is not known here.
_CPP17_FEATURES = _words(
    """aggregate_bases aggregate_nsdmi alias_templates aligned_new attributes binary_literals
    capture_star_this constexpr decltype decltype_auto deduction_guides delegating_constructors
    digit_separators enumerator_attributes exceptions fold_expressions generic_lambdas
    guaranteed_copy_elision hex_float if_constexpr inheriting_constructors init_captures
    initializer_lists inline_variables lambdas namespace_attributes nested_namespace_definitions
    noexcept_function_type nontype_template_args nontype_template_parameter_auto nsdmi
    range_based_for raw_strings ref_qualifiers return_type_deduction rtti rvalue_references
    sized_deallocation static_assert structured_bindings template_auto template_template_args
    threadsafe_static_init unicode_characters unicode_literals user_defined_literals
    variable_templates variadic_templates variadic_using"""
)
_LATER_FEATURES = _words(
    """char8_t concepts conditional_explicit consteval constexpr_dynamic_alloc constinit
    designated_initializers explicit_this_parameter if_consteval impl_coroutine
    impl_three_way_comparison modules multidimensional_subscript using_enum lib_barrier
    lib_bit_cast lib_concepts lib_coroutine lib_expected lib_format lib_jthread lib_latch
    lib_print lib_ranges lib_semaphore lib_span"""
)
_HAS_INCLUDE = re.compile(r"__has_include\s*\(\s*[<\"]\s*([^>\"]*?)\s*[>\"]\s*\)")
_KNOWN_HEADERS = _words(
    """algorithm array bitset cassert cctype climits cmath cstddef cstdint cstdio cstdlib cstring
    ctime deque forward_list functional iomanip iostream iterator limits list map memory numeric
    optional queue random set sstream stack string string_view tuple type_traits unordered_map
    unordered_set utility valarray variant vector bits/stdc++.h stdio.h stdlib.h string.h math.h
    unistd.h"""
)
_FOREIGN_HEADERS = _words("windows.h conio.h dos.h graphics.h direct.h intrin.h")


def _predefined(name: str) -> bool | None:
    """Whether the judge's compiler defines ``name`` by itself; None when this is not known."""
    if name in _PREDEFINED:
        return True
    if _NEVER_DEFINED.fullmatch(name):
        return False
    feature = name.removeprefix("__cpp_")
    if feature != name and (feature in _CPP17_FEATURES or feature in _LATER_FEATURES):
        return feature in _CPP17_FEATURES
    return None


def _has_include(match: re.Match[str]) -> str:
    header = match.group(1)
    if header in _KNOWN_HEADERS:
        return " 1 "
    return " 0 " if header.lower() in _FOREIGN_HEADERS else " __unknown_header "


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
    text = re.sub(r"/\*.*?(\*/|$)", " ", text, flags=re.DOTALL)
    return text.split("//", 1)[0].strip()


@dataclass
class _Frame:
    parent_active: bool
    taken: bool = False
    unknown: bool = False
    current: bool = False


class _Unknown(Exception):
    """The condition depends on something this file does not decide."""


def _is_defined(name: str, defined: dict[str, str | None], maybe: set[str]) -> bool | None:
    if name in maybe:
        return None
    if name in defined:
        return True
    known = _predefined(name)
    if known is None and not _is_header_macro(name):
        return False
    return known


def _fits(value: int) -> int | None:
    """The value, unless it leaves the 64-bit range where C and Python agree."""
    return value if abs(value) < 1 << 63 else None


class _Evaluator:
    def __init__(
        self, defined: dict[str, str | None], maybe: set[str], text: str, steps: Steps
    ) -> None:
        self._steps = steps
        self._defined = defined
        self._maybe = maybe
        self._tokens: list[str] = []
        position = 0
        text = _HAS_INCLUDE.sub(_has_include, text).strip()
        while position < len(text):
            match = _TOKEN.match(text, position)
            if match is None or match.end() == position:
                raise _Unknown
            token = match.group(0).strip()
            self._tokens.append(_ALTERNATIVE.get(token, token))
            position = match.end()
        self._at = 0
        self._depth = 0

    def run(self) -> int | None:
        """The value of the whole text; None when the file alone does not decide it."""
        if not self._tokens:
            return None
        value = self._ternary()
        return value if self._at == len(self._tokens) else None

    def _peek(self) -> str:
        return self._tokens[self._at] if self._at < len(self._tokens) else ""

    def _take(self) -> str:
        token = self._peek()
        self._at += 1
        return token

    # The value is an int, or None when it cannot be known; None only wins where C would
    # still need the value.
    def _ternary(self) -> int | None:
        condition = self._or()
        if self._peek() != "?":
            return condition
        self._take()
        yes = self._ternary()
        if self._take() != ":":
            raise _Unknown
        no = self._ternary()
        return None if condition is None else (yes if condition else no)

    def _or(self) -> int | None:
        left = self._and()
        while self._peek() == "||":
            self._take()
            right = self._and()
            left = 1 if left or right else (None if left is None or right is None else 0)
        return left

    def _and(self) -> int | None:
        left = self._bits("|^&")
        while self._peek() == "&&":
            self._take()
            right = self._bits("|^&")
            both_known = left is not None and right is not None
            left = 0 if left == 0 or right == 0 else (1 if both_known else None)
        return left

    def _bits(self, operators: str) -> int | None:
        """``|``, ``^`` and ``&``, from the loosest to the tightest."""
        if not operators:
            return self._equality()
        op, tighter = operators[0], operators[1:]
        left = self._bits(tighter)
        while self._peek() == op:
            self._take()
            right = self._bits(tighter)
            if left is None or right is None:
                left = None
            else:
                left = {"|": left | right, "^": left ^ right, "&": left & right}[op]
        return left

    def _equality(self) -> int | None:
        left = self._relational()
        while self._peek() in ("==", "!="):
            op = self._take()
            right = self._relational()
            left = None if left is None or right is None else int((left == right) == (op == "=="))
        return left

    def _relational(self) -> int | None:
        left = self._shift()
        while self._peek() in ("<", ">", "<=", ">="):
            op = self._take()
            right = self._shift()
            if left is None or right is None:
                left = None
                continue
            left = int(
                {
                    "<": left < right,
                    ">": left > right,
                    "<=": left <= right,
                    ">=": left >= right,
                }[op]
            )
        return left

    def _shift(self) -> int | None:
        left = self._sum()
        while self._peek() in ("<<", ">>"):
            op = self._take()
            right = self._sum()
            if left is None or right is None or not 0 <= right < 64:
                left = None
            else:
                left = _fits(left << right) if op == "<<" else left >> right
        return left

    def _sum(self) -> int | None:
        left = self._product()
        while self._peek() in ("+", "-"):
            op = self._take()
            right = self._product()
            if left is None or right is None:
                left = None
            else:
                left = _fits(left + right if op == "+" else left - right)
        return left

    def _product(self) -> int | None:
        left = self._unary()
        while self._peek() in ("*", "/", "%"):
            op = self._take()
            right = self._unary()
            if left is None or right is None or (op != "*" and right == 0):
                left = None
            elif op == "*":
                left = _fits(left * right)
            else:
                quotient = abs(left) // abs(right) * (1 if (left < 0) == (right < 0) else -1)
                left = quotient if op == "/" else left - right * quotient
        return left

    def _unary(self) -> int | None:
        token = self._peek()
        if token == "!":
            self._take()
            value = self._unary()
            return None if value is None else int(value == 0)
        if token in ("-", "+", "~"):
            self._take()
            value = self._unary()
            if value is None or token == "+":
                return value
            return -value if token == "-" else ~value
        if token == "(":
            self._take()
            value = self._ternary()
            if self._take() != ")":
                raise _Unknown
            return value
        return self._atom()

    def _atom(self) -> int | None:
        self._steps.spend()  # macros that repeat each other grow exponentially when written out
        token = self._take()
        if token[:1] == "'":
            return ord(token[1]) if token[1] < "\x80" else None
        if token[:1].isdigit():
            return _number(token)
        if token == "defined":
            if self._peek() == "(":
                self._take()
                name = self._take()
                if self._take() != ")":
                    raise _Unknown
            else:
                name = self._take()
            known = _is_defined(name, self._defined, self._maybe)
            return None if known is None else int(known)
        if re.fullmatch(r"[A-Za-z_]\w*", token):
            if self._peek() == "(":
                raise _Unknown  # a function-like macro or a call: not decided here
            return self._value(token)
        raise _Unknown

    def _value(self, name: str) -> int | None:
        if name in ("true", "false"):
            return int(name == "true")
        known = _is_defined(name, self._defined, self._maybe)
        if not known:
            return None if known is None else 0
        body = self._defined[name] if name in self._defined else _PREDEFINED.get(name)
        if body is None or self._depth > 8:
            return None
        try:
            inner = _Evaluator(self._defined, self._maybe, body, self._steps)
            inner._depth = self._depth + 1
            return inner.run()
        except _Unknown:
            return None


def _number(token: str) -> int | None:
    digits = token.replace("'", "").rstrip("uUlLzZ")
    if len(digits) > 64:
        return None
    if re.fullmatch(r"0[xX][0-9A-Fa-f]+|0[bB][01]+", digits):
        return _fits(int(digits, 0))
    if not digits.isdigit():
        return None
    octal = re.fullmatch(r"0[0-7]+", digits) is not None
    return _fits(int(digits, 8 if octal else 10))


def _decide(
    kind: str, rest: str, defined: dict[str, str | None], maybe: set[str], steps: Steps
) -> bool | None:
    text = _strip_comments(rest)
    try:
        if kind in ("ifdef", "ifndef", "elifdef", "elifndef"):
            match = re.match(r"[A-Za-z_]\w*", text)
            if match is None:
                return None
            result = _is_defined(match.group(0), defined, maybe)
            if result is None:
                return None
            return result if kind in ("ifdef", "elifdef") else not result
        value = _Evaluator(defined, maybe, text, steps).run()
        return None if value is None else value != 0
    except _Unknown:
        return None


def _open_comment(rest: str) -> str:
    """What must stay of an ``#if`` line: the start of a comment that goes on below it."""
    text = re.sub(r"/\*.*?\*/", " ", rest).split("//", 1)[0]
    return "/*" if "/*" in text else ""


def drop_dead_branches(source: str, steps: Steps) -> str:
    """Blank the preprocessor branches that this file never compiles, and the ``#if`` lines.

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
            stack.append(frame)
            out.append(_open_comment(rest) if active() else "")
        elif name in ("elif", "elifdef", "elifndef", "else", "endif") and stack:
            frame = stack[-1]
            if name == "endif":
                stack.pop()
            elif name == "else":
                enter(frame, True)
            else:
                live = frame.parent_active
                enter(frame, _decide(name, rest, defined, maybe, steps) if live else None)
            out.append(_open_comment(rest) if active() else "")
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
