"""G4, cost cap per lab: how much a lab may spend on model calls before the rest is unsure.

The judge asks a gate before every call it starts, retries and fallback models included. A gate
that is exhausted means no call starts and the pair is unsure with cause ``cost_cap``. A call
whose price is unknown counts as ``CALL_ESTIMATE_USD``.
"""

from __future__ import annotations

import threading
from collections.abc import Mapping
from typing import Any

import psycopg

CALL_ESTIMATE_USD = 0.0005
CAP_FLOOR_USD = 0.05
DEFAULT_CLI_CAP_USD = 0.15


def lab_cost_cap_usd(students: int, constraints: int, override_usd: float | None = None) -> float:
    """Two estimated calls per student and constraint, never below the floor.

    ``override_usd`` is where a per-lab setting replaces the formula.
    """
    if override_usd is not None:
        return override_usd
    return max(CAP_FLOOR_USD, 2 * students * constraints * CALL_ESTIMATE_USD)


def cap_reached(spent_usd: float, cap_usd: float) -> str | None:
    """The reason shown to the TA when ``spent_usd`` has reached the cap, else None."""
    if round(spent_usd, 6) < round(cap_usd, 6):
        return None
    return (
        f"lab cost cap reached: {spent_usd:.4f} / {cap_usd:.4f} USD spent; "
        "not reviewed by the model"
    )


class MemoryGate:
    """Spend counted in memory (the CLI keeps one per problem folder)."""

    def __init__(self, cap_usd: float) -> None:
        self._cap = cap_usd
        self._spent = 0.0
        self._lock = threading.Lock()

    def exhausted(self) -> str | None:
        with self._lock:
            return cap_reached(self._spent, self._cap)

    def record(self, cost_usd: float | None) -> None:
        with self._lock:
            self._spent += CALL_ESTIMATE_USD if cost_usd is None else cost_usd


_SPENT = """
select coalesce(sum(coalesce(a.estimated_cost_usd, %(estimate)s)), 0)
from checker_model_attempts a
join submissions s on s.id = a.submission_id
where s.lab_id = %(lab)s
"""


class DbGate:
    """Spend read from checker_model_attempts, which every worker writes after each attempt.

    Workers that run in parallel each read the table before their own call, so the lab can
    exceed the cap by the calls that were already in flight. When the table cannot be read in
    time (a lock, a timeout) the gate falls back to what this submission has spent itself, so a
    telemetry outage never stops grading.
    """

    def __init__(self, conninfo: Mapping[str, Any], lab_id: object, cap_usd: float) -> None:
        options = f"{conninfo.get('options', '')} -c statement_timeout=1000 -c lock_timeout=750"
        self._conninfo = {**conninfo, "connect_timeout": 2, "options": options.strip()}
        self._lab = lab_id
        self._cap = cap_usd
        self._own = 0.0

    def exhausted(self) -> str | None:
        spent = self._own
        try:
            with psycopg.connect(**self._conninfo, autocommit=True) as conn:
                row = conn.execute(
                    _SPENT, {"estimate": CALL_ESTIMATE_USD, "lab": self._lab}
                ).fetchone()
            spent = max(spent, float(row[0]) if row else 0.0)
        except psycopg.Error:
            pass
        return cap_reached(spent, self._cap)

    def record(self, cost_usd: float | None) -> None:
        self._own += CALL_ESTIMATE_USD if cost_usd is None else cost_usd
