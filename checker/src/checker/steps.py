"""A step budget for the hard rules: code that could run without an end counts its steps here."""

from __future__ import annotations


class TooManySteps(Exception):
    """The source needs more steps than the budget; the caller must not guess a verdict."""


class Steps:
    def __init__(self, limit: int) -> None:
        self._left = limit

    def spend(self, count: int = 1) -> None:
        self._left -= count
        if self._left < 0:
            raise TooManySteps
