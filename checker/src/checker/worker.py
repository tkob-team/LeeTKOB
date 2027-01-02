"""leetkob-check-worker: claim check_jobs, run the checker pipeline, write findings.

Queue rules follow docs/contract/internal-judge.md (FOR UPDATE SKIP LOCKED, lease token,
completion only under the live lease) and table ownership follows
docs/contract/pa3-boundaries.md (findings written once per pair with ON CONFLICT DO
NOTHING; model_calls never stores the prompt, the code or a key).
"""

from __future__ import annotations

import argparse
import hashlib
import os
import sys
import time
import uuid
from collections.abc import Mapping, Sequence
from dataclasses import dataclass
from datetime import timedelta
from typing import Any, Literal
from urllib.parse import parse_qsl, urlsplit

import psycopg
from psycopg.types.json import Jsonb

from checker.cli import Constraint, Pair, decide, semantic_judge
from checker.cost_cap import DbGate, daily_cap_from_env, lab_cost_cap_usd
from checker.hard_rules import Evidence, RuleResult
from checker.otlp import step
from checker.redact import normalize_for_reuse
from checker.semantic import Judgement, SemanticCase, SemanticJudge
from checker.trace import log_event, trace_constraint, trace_submission

Outcome = Literal["idle", "completed", "lost"]
Source = Literal["hard_rule", "model", "guardrail"]

_CLAIM = """
with candidate as (
  select submission_id
  from check_jobs
  where finished_at is null
    and (lease_expires_at is null or lease_expires_at <= statement_timestamp())
  order by enqueued_at, submission_id
  limit 1
  for update skip locked
)
update check_jobs j
set lease_token = %(token)s,
    lease_expires_at = clock_timestamp() + %(millis)s * interval '1 millisecond'
from candidate c
join submissions s on s.id = c.submission_id
where j.submission_id = c.submission_id
returning j.submission_id, s.lab_id, s.code, j.lease_token
"""

# Lock the job row, then sample the clock: a lease that expired while waiting for the lock
# is rejected (same rule as judge_jobs).
_LOCK_LIVE_LEASE = """
select clock_timestamp() < lease_expires_at
from check_jobs
where submission_id = %(submission)s and lease_token = %(token)s and finished_at is null
for update
"""


# A TA may edit the constraints of a lab until it is published (docs/contract/constraint-edits.md).
# An edit holds the lab row for update, so this lock waits for it, and an edit waits for the end of
# the transaction that stores findings.
_LOCK_LAB = "select 1 from labs where id = %(lab)s for share"

# The constraints that this submission has no finding for.
_OPEN_CONSTRAINTS = """
select c.code, c.text
from lab_constraints c
where c.lab_id = %(lab)s and not exists (
  select 1 from findings f
  where f.submission_id = %(submission)s and f.constraint_code = c.code)
order by c.ordinal, c.code
"""


@dataclass(frozen=True)
class Claim:
    submission_id: uuid.UUID
    lab_id: uuid.UUID
    code: str
    lease_token: uuid.UUID


def sha256_hex(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


_REUSABLE = """
select f.submission_id, f.verdict, f.evidence, f.reason, f.unsure_cause
from findings f
join submissions s on s.id = f.submission_id
where s.lab_id = %(lab)s
  and f.constraint_code = %(code)s
  and (f.code_sha256 = %(code_hash)s
       or f.normalized_code_sha256 = %(normalized_code_hash)s)
  and f.constraint_text_sha256 = %(text_hash)s
  and f.source = 'model'
  and f.submission_id <> %(submission)s
order by f.created_at, f.submission_id
limit 1
"""


class _ReuseJudge:
    """Copies a model verdict for equivalent code under the same lab and constraint.

    Only findings that the model itself answered qualify (source ``model``): a timeout, a
    failed call or the cost cap never does. The copy is made before the cost gate is asked.
    """

    def __init__(
        self,
        conninfo: Mapping[str, Any],
        inner: SemanticJudge,
        claim: Claim,
        constraint_code: str,
        code_hash: str,
        text_hash: str,
        normalized_code_hash: str | None,
    ) -> None:
        self._conninfo = dict(conninfo)
        self._inner = inner
        self._claim = claim
        self._params = {
            "lab": claim.lab_id,
            "code": constraint_code,
            "code_hash": code_hash,
            "normalized_code_hash": normalized_code_hash,
            "text_hash": text_hash,
            "submission": claim.submission_id,
        }

    def judge(self, case: SemanticCase) -> Judgement:
        with psycopg.connect(**self._conninfo, autocommit=True) as conn:
            row = conn.execute(_REUSABLE, self._params).fetchone()
        if row is None:
            return self._inner.judge(case)
        source, verdict, evidence, reason, cause = row
        lines = case.source.split("\n")
        evidence_lines = [int(entry["line"]) for entry in evidence]
        if any(not 1 <= line <= len(lines) for line in evidence_lines):
            return self._inner.judge(case)
        shown = (
            f"reused the model verdict of submission {source} "
            "(same lab, constraint and equivalent source)"
        )
        result = RuleResult(
            verdict,
            tuple(Evidence(line, lines[line - 1].rstrip("\r")) for line in evidence_lines),
            f"{shown}: {reason}" if reason else shown,
            cause,
        )
        call: dict[str, object] = {
            "called": False,
            "decided_by": "model",
            "outcome": "ok",
            "reused_from": str(source),
        }
        return Judgement(result, call)


@dataclass(frozen=True)
class Finding:
    constraint_code: str
    judgement: Judgement
    code_sha256: str = ""
    constraint_text_sha256: str = ""
    normalized_code_sha256: str | None = None

    @property
    def source(self) -> Source:
        call = self.judgement.call
        if call.get("decided_by") == "hard_rule":
            return "hard_rule"
        if call.get("decided_by") == "model" and call.get("outcome") == "ok":
            return "model"
        return "guardrail"  # a limit, a failed call or no model turned the pair into unsure


def conninfo_from_env(env: Mapping[str, str] | None = None) -> dict[str, Any]:
    """psycopg connection settings from the backend's DB_URL (JDBC), DB_USER, DB_PASSWORD."""
    env = os.environ if env is None else env
    url = env.get("DB_URL", "").strip()
    if not url.startswith("jdbc:postgresql://"):
        raise ValueError("DB_URL must look like jdbc:postgresql://host:port/database")
    parts = urlsplit(url.removeprefix("jdbc:"))
    info: dict[str, Any] = {
        "host": parts.hostname or "localhost",
        "port": parts.port or 5432,
        "dbname": parts.path.lstrip("/"),
    }
    info.update(dict(parse_qsl(parts.query)))
    info["user"] = env.get("DB_USER", "")
    info["password"] = env.get("DB_PASSWORD", "")
    return info


class CheckWorker:
    def __init__(
        self,
        conninfo: Mapping[str, Any],
        judge: SemanticJudge,
        *,
        lease: timedelta,
        daily_cap_usd: float | None = None,
    ) -> None:
        if lease.total_seconds() * 1000 < 1:
            raise ValueError("the lease must be at least one millisecond")
        self._conninfo = dict(conninfo)
        self._judge = judge
        self._lease_ms = int(lease.total_seconds() * 1000)
        self._daily_cap_usd = daily_cap_usd

    def _connect(self) -> psycopg.Connection[Any]:
        return psycopg.connect(**self._conninfo, autocommit=True)

    def claim(self) -> Claim | None:
        """Claim the oldest eligible job and commit the lease before any grading."""
        with self._connect() as conn:
            row = conn.execute(_CLAIM, {"token": uuid.uuid4(), "millis": self._lease_ms}).fetchone()
        if row is None:
            return None
        return Claim(row[0], row[1], row[2], row[3])

    def grade(self, claim: Claim) -> list[Finding]:
        """Run the CLI pipeline (hard rules first, then the semantic judge) outside any lock."""
        with self._connect() as conn:
            lab = conn.execute(
                "select statement_md, cost_cap_usd from labs where id = %s", (claim.lab_id,)
            ).fetchone()
            count = conn.execute(
                "select count(*) from lab_constraints where lab_id = %s", (claim.lab_id,)
            ).fetchone()
            # After an edit only the edited constraint is open: the others keep their finding and
            # cost nothing again.
            constraints = conn.execute(
                _OPEN_CONSTRAINTS, {"lab": claim.lab_id, "submission": claim.submission_id}
            ).fetchall()
            students = conn.execute(
                """
                select count(*) from class_members m
                join users u on u.id = m.user_id and u.role = 'STUDENT'
                join labs l on l.class_id = m.class_id
                where l.id = %s
                """,
                (claim.lab_id,),
            ).fetchone()
        statement = str(lab[0]) if lab is not None else ""
        override = float(lab[1]) if lab is not None and lab[1] is not None else None
        cap = lab_cost_cap_usd(
            int(students[0]) if students else 0, int(count[0]) if count else 0, override
        )
        gate = DbGate(self._conninfo, claim.lab_id, cap, self._daily_cap_usd)
        found: list[Finding] = []
        code_hash = sha256_hex(claim.code)
        normalized_source = normalize_for_reuse(claim.code)
        normalized_code_hash = (
            hashlib.sha256(normalized_source).hexdigest() if normalized_source is not None else None
        )
        for code, text in constraints:
            # The pair label stays local; SemanticCase never carries the submission id.
            pair = Pair("submission", Constraint(str(code), str(text)), statement, claim.code)
            with trace_constraint(str(claim.submission_id), str(code)):
                text_hash = sha256_hex(str(text))
                judge = _ReuseJudge(
                    self._conninfo,
                    self._judge,
                    claim,
                    str(code),
                    code_hash,
                    text_hash,
                    normalized_code_hash,
                )
                finding = Finding(
                    str(code),
                    decide(pair, judge, gate=gate),
                    code_sha256=code_hash,
                    constraint_text_sha256=text_hash,
                    normalized_code_sha256=normalized_code_hash,
                )
                log_event(
                    "constraint_decided",
                    source=finding.source,
                    verdict=finding.judgement.result.verdict,
                )
            found.append(finding)
        return found

    def complete(self, claim: Claim, found: Sequence[Finding]) -> bool:
        """Write model_calls, findings and the job completion atomically under a live lease."""
        with self._connect() as conn, conn.transaction():
            conn.execute(_LOCK_LAB, {"lab": claim.lab_id})
            live = conn.execute(
                _LOCK_LIVE_LEASE,
                {"submission": claim.submission_id, "token": claim.lease_token},
            ).fetchone()
            if live is None or not live[0]:
                return False
            expected = conn.execute(
                _OPEN_CONSTRAINTS, {"lab": claim.lab_id, "submission": claim.submission_id}
            ).fetchall()
            graded = [(f.constraint_code, f.constraint_text_sha256) for f in found]
            if [(str(code), sha256_hex(str(text))) for code, text in expected] != graded:
                # A constraint was edited while this submission was graded: nothing is stored and
                # the job is free again at once.
                conn.execute(
                    """
                    update check_jobs set lease_token = null, lease_expires_at = null
                    where submission_id = %s
                    """,
                    (claim.submission_id,),
                )
                log_event("check_outdated", submission_id=str(claim.submission_id))
                return False
            for finding in found:
                call_id = self._insert_model_call(conn, claim.submission_id, finding)
                result = finding.judgement.result
                conn.execute(
                    """
                    insert into findings (submission_id, constraint_code, verdict, source,
                                          evidence, reason, unsure_cause, model_call_id,
                                          code_sha256, constraint_text_sha256,
                                          normalized_code_sha256)
                    values (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)
                    on conflict (submission_id, constraint_code) do nothing
                    """,
                    (
                        claim.submission_id,
                        finding.constraint_code,
                        result.verdict,
                        finding.source,
                        Jsonb([{"line": e.line, "text": e.text} for e in result.evidence]),
                        result.reason,
                        result.unsure_cause if result.verdict == "unsure" else None,
                        call_id,
                        finding.code_sha256,
                        finding.constraint_text_sha256,
                        finding.normalized_code_sha256,
                    ),
                )
            conn.execute(
                """
                update check_jobs
                set finished_at = clock_timestamp(), lease_token = null, lease_expires_at = null
                where submission_id = %s
                """,
                (claim.submission_id,),
            )
        return True

    @staticmethod
    def _insert_model_call(
        conn: psycopg.Connection[Any], submission: uuid.UUID, finding: Finding
    ) -> uuid.UUID | None:
        call = finding.judgement.call
        if call.get("called") is not True:
            return None
        call_id = uuid.uuid4()
        cost = call.get("cost_usd")
        conn.execute(
            """
            insert into model_calls (id, submission_id, provider_request_id, model, input_tokens,
                                     output_tokens, latency_ms, cost_usd, outcome)
            values (%s, %s, %s, %s, %s, %s, %s, %s, %s)
            """,
            (
                call_id,
                submission,
                call.get("provider_request_id"),
                str(call.get("model") or ""),
                _int(call.get("input_tokens")),
                _int(call.get("output_tokens")),
                _int(call.get("latency_ms")),
                cost if isinstance(cost, (int, float)) else 0,  # unknown price: no estimate
                str(call.get("outcome") or "unknown"),
            ),
        )
        return call_id

    def _persist_model_attempt(self, entry: dict[str, object]) -> None:
        options = (
            f"{self._conninfo.get('options', '')} -c statement_timeout=1000 -c lock_timeout=750"
        ).strip()
        telemetry_conninfo = {**self._conninfo, "connect_timeout": 2, "options": options}
        try:
            with psycopg.connect(**telemetry_conninfo, autocommit=True) as conn:
                conn.execute(
                    """
                    insert into checker_model_attempts
                        (call_id, attempt, submission_id, model, outcome, latency_ms,
                         estimated_cost_usd)
                    values (%s, %s, %s, %s, %s, %s, %s)
                    on conflict (call_id, attempt) do nothing
                    """,
                    (
                        entry["model_call_id"],
                        entry["attempt"],
                        entry["submission_id"],
                        entry["model"],
                        entry["outcome"],
                        entry["latency_ms"],
                        entry.get("cost_usd"),
                    ),
                )
        except psycopg.Error as error:
            log_event("model_telemetry_unavailable", level="WARN", error_type=type(error).__name__)

    def run_once(self) -> Outcome:
        claim = self.claim()
        if claim is None:
            return "idle"
        with trace_submission(str(claim.submission_id), self._persist_model_attempt):
            started = time.monotonic()
            log_event("checker_claimed")
            try:
                found = self.grade(claim)
                with step(str(claim.submission_id), "checker.findings.persist"):
                    outcome: Outcome = "completed" if self.complete(claim, found) else "lost"
            except Exception as error:
                log_event("checker_failed", level="WARN", error_type=type(error).__name__)
                raise
            log_event(
                "checker_finished",
                outcome=outcome,
                findings=len(found),
                duration_ms=round((time.monotonic() - started) * 1000),
            )
            return outcome


def _int(value: object) -> int:
    return value if isinstance(value, int) else 0


def parse_args(argv: Sequence[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        prog="leetkob-check-worker", description="Claim check_jobs and write findings."
    )
    parser.add_argument("--once", action="store_true", help="handle at most one job, then exit")
    parser.add_argument("--poll-seconds", type=float, default=2.0, help="wait when idle")
    parser.add_argument(
        "--lease-seconds",
        type=float,
        default=600.0,
        help="lease per job; longer than all model calls of one submission (default 600)",
    )
    parser.add_argument("--no-fallback", action="store_true", help="never use fallback models")
    parser.add_argument("--timeout", type=float, default=30.0, help="seconds per model call")
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    args = parse_args(argv)
    try:
        conninfo = conninfo_from_env()
    except ValueError as error:
        print(f"leetkob-check-worker: {error}", file=sys.stderr)
        return 2
    judge = semantic_judge(argparse.Namespace(no_fallback=args.no_fallback, timeout=args.timeout))
    worker = CheckWorker(
        conninfo,
        judge,
        lease=timedelta(seconds=args.lease_seconds),
        daily_cap_usd=daily_cap_from_env(),
    )
    while True:
        outcome = worker.run_once()
        if args.once:
            return 0
        if outcome == "idle":
            time.sleep(args.poll_seconds)


if __name__ == "__main__":
    raise SystemExit(main())
