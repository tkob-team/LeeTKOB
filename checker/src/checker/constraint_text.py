"""Which names of a ban-list constraint are banned, and which it only allows or recommends.

Every name in backticks is a banned name (``hard_rules.banned_names``). A TA may also write "Use
`new` instead" or "`malloc` and `new` are allowed". The text is cut into clauses, and a clause
that allows or recommends something turns its names into advice. When the text is not clear the
name stays banned; a name that is banned anywhere is banned.
"""

from __future__ import annotations

import re

_NAME = re.compile(r"`([^`]+)`")
_MASK = "\0"  # stands for one name, so that its text is never read as a sentence
# A sentence ends here; the next one starts as part of the ban again.
_SENTENCE = re.compile(r"[.!?;]+(?=\s|$|\))|\n\s*\n")
# What follows one of these words is read on its own, not as more of the list before it.
_CONTRAST = re.compile(
    r"\b(?=(?:but|however|except|excluding|unless|although|though|whereas|while)\b)"
    r"|\b(?:and|then)\b(?=\s+(?:please\s+)?(?:use|write|prefer)\b)",
    re.IGNORECASE,
)
_CLAUSE = re.compile(r"[,:()\u2013\u2014]|\s-+\s")
_BANS = re.compile(
    r"\b(?:not|never|cannot|without|avoid|forbidden|forbids?|banned|prohibited|disallowed|no)\b"
    r"|n['\u2019]t\b",
    re.IGNORECASE,
)
_ALLOWS = re.compile(
    r"\b(?:allowed|permitted|acceptable|fine|ok|okay)\b"
    r"|\b(?:you|students?)\s+(?:may|can|should|must)\b"
    r"|\b(?:may|can|should|must)\s+(?:still\s+)?(?:be\s+used|use)\b"
    r"|\binstead\b(?!\s+of\b)|\brecommended\b",
    re.IGNORECASE,
)
_ADVISES = re.compile(
    r"^\W*(?:(?:but|and|then|instead|please|just|only|rather)\W+)*"
    r"(?:use|write|call|prefer|implement|try|choose|except|excluding|other\s+than)\b(?!\s+(?:of|to)\b)",
    re.IGNORECASE,
)


def advised_names(text: str) -> set[str]:
    """Names that appear only in clauses that allow or recommend them."""
    names = iter([name.strip() for name in _NAME.findall(text)])
    banned: set[str] = set()
    advised: set[str] = set()
    for sentence in _SENTENCE.split(_NAME.sub(_MASK, text)):
        before = False
        for passage in _CONTRAST.split(sentence):
            readings = _read(passage)
            # A list takes the reading it ends with: "`a`, `b` and `c` are allowed".
            named = (r for part, r in readings if r is not None and _MASK in part)
            reading = next(named, before)
            for part, own in readings:
                reading = reading if own is None else own
                for _ in range(part.count(_MASK)):
                    (advised if reading else banned).add(next(names))
            before = reading
    return advised - banned


def _read(passage: str) -> list[tuple[str, bool | None]]:
    """The clauses of a passage: advice, a ban, or None for one that only goes on with a list."""
    found: list[tuple[str, bool | None]] = []
    for clause in _CLAUSE.split(passage):
        ban = _BANS.search(clause)
        if _ADVISES.match(clause):
            # "use `a`, never `b`", "write `a` without `b`"
            cut = len(clause) if ban is None else ban.start()
            found.append((clause[:cut], True))
            found += [(clause[cut:], False)] if ban is not None else []
        elif ban is not None:
            found.append((clause, False))
        else:
            found.append((clause, True if _ALLOWS.search(clause) else None))
    return found
