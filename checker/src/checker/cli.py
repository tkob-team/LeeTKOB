"""leetkob-check: write one prediction line per (solution, constraint) of a dataset folder.

The dataset layout is the one in eval/dev/README.md. Only statement.md and constraints.json
are read for each problem; there is no per-problem configuration.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import time
from collections.abc import Sequence
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from pathlib import Path

from checker.cost_cap import DEFAULT_CLI_CAP_USD, MemoryGate
from checker.hard_rules import RuleResult, check
from checker.semantic import CostGate, Judgement, SemanticCase, SemanticJudge, UnsureJudge
from checker.trace import log_event, trace_phase


@dataclass(frozen=True)
class Constraint:
    id: str
    text: str


@dataclass(frozen=True)
class Pair:
    solution: str
    constraint: Constraint
    statement: str
    source: str


def model_off() -> bool:
    return os.environ.get("MODEL_OFF", "").strip() == "1"


def configured_models(*, no_fallback: bool) -> list[str]:
    first = os.environ.get("GEMINI_MODEL", "").strip()
    if not first:
        return []
    if no_fallback:
        return [first]
    rest = os.environ.get("GEMINI_FALLBACK_MODELS", "").split(",")
    return [first] + [m.strip() for m in rest if m.strip()]


def semantic_judge(args: argparse.Namespace) -> SemanticJudge:
    """The judge for semantic constraints. MODEL_OFF=1 never loads a network client."""
    if model_off():
        return UnsureJudge("MODEL_OFF=1: semantic constraints are not checked")
    api_key = os.environ.get("GEMINI_API_KEY", "").strip()
    models = configured_models(no_fallback=args.no_fallback)
    if not api_key or not models:
        return UnsureJudge("GEMINI_API_KEY or GEMINI_MODEL is not set")
    from checker.model_judge import GeminiClient, GeminiJudge

    return GeminiJudge(
        GeminiClient(api_key),
        models,
        rpm=float(os.environ.get("GEMINI_RPM", "").strip() or 15),
        timeout_s=args.timeout,
        fallback=not args.no_fallback,
    )


def cost_cap_from_env() -> float:
    """USD one problem folder may spend on model calls (CHECK_COST_CAP_USD, default 0.15)."""
    raw = os.environ.get("CHECK_COST_CAP_USD", "").strip()
    try:
        cap = float(raw) if raw else DEFAULT_CLI_CAP_USD
    except ValueError:
        return DEFAULT_CLI_CAP_USD
    return cap if cap >= 0 else DEFAULT_CLI_CAP_USD


def load_constraints(problem: Path) -> list[Constraint]:
    raw = json.loads((problem / "constraints.json").read_text(encoding="utf-8"))
    return [Constraint(str(item["id"]), str(item["text"])) for item in raw]


def pairs(data: Path) -> list[Pair]:
    found: list[Pair] = []
    for problem in sorted(p for p in (data / "problems").iterdir() if p.is_dir()):
        statement_file = problem / "statement.md"
        statement = statement_file.read_text(encoding="utf-8") if statement_file.exists() else ""
        constraints = load_constraints(problem)
        for solution in sorted((data / "solutions" / problem.name).glob("*.cpp")):
            source = solution.read_text(encoding="utf-8", errors="replace")
            name = f"{problem.name}/{solution.stem}"
            found += [Pair(name, c, statement, source) for c in constraints]
    return found


def past_deadline(deadline_s: float) -> Judgement:
    """Unsure for a semantic pair whose model call had not started when the deadline passed."""
    reason = f"checker deadline of {deadline_s:g} s reached before the model call"
    call: dict[str, object] = {
        "called": False,
        "decided_by": "deadline",
        "unsure_cause": "timeout",
    }
    return Judgement(RuleResult("unsure", (), reason, "timeout"), call)


def decide(
    pair: Pair,
    judge: SemanticJudge,
    ends_at: float | None = None,
    deadline_s: float = 0,
    gate: CostGate | None = None,
) -> Judgement:
    try:
        with trace_phase("checker.hard_rule"):
            result = check(pair.source, pair.constraint.text)
    except Exception as error:  # one source must never stop the worker or cost points
        log_event("hard_rule_failed", level="WARN", error_type=type(error).__name__)
        reason = f"hard rule failed: {type(error).__name__}"
        return Judgement(RuleResult("unsure", (), reason), {"called": False, "decided_by": "error"})
    if result is not None:
        return Judgement(result, {"called": False, "decided_by": "hard_rule"})
    if ends_at is not None and time.monotonic() >= ends_at:
        return past_deadline(deadline_s)
    case = SemanticCase(
        pair.statement, pair.constraint.id, pair.constraint.text, pair.source, gate, ends_at
    )
    try:
        with trace_phase("checker.semantic"):
            return judge.judge(case)
    except Exception as error:  # a failing judge must never become a deduction
        reason = f"semantic judge failed: {type(error).__name__}"
        return Judgement(RuleResult("unsure", (), reason), {"called": False, "decided_by": "error"})


def parse_args(argv: Sequence[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        prog="leetkob-check", description="Check every (solution, constraint) of a dataset."
    )
    parser.add_argument("--data", required=True, type=Path, help="dataset folder")
    parser.add_argument("--out", required=True, type=Path, help="prediction file (.jsonl)")
    parser.add_argument("--call-log", type=Path, help="write one call-log line per pair here")
    parser.add_argument("--concurrency", type=int, default=1, help="parallel pairs (default 1)")
    parser.add_argument(
        "--no-fallback",
        action="store_true",
        help="use only GEMINI_MODEL, never GEMINI_FALLBACK_MODELS",
    )
    parser.add_argument(
        "--timeout", type=float, default=30.0, help="seconds per model call (default 30)"
    )
    parser.add_argument(
        "--deadline",
        type=float,
        default=1200.0,
        help="seconds after which no new model call starts; the remaining semantic pairs are "
        "unsure (default 1200, leaving about 5 minutes before the 30-minute kill of a "
        "held-out run even with a call in flight)",
    )
    args = parser.parse_args(argv)
    if args.concurrency < 1:
        parser.error("--concurrency must be at least 1")
    if args.deadline <= 0:
        parser.error("--deadline must be positive")
    return args


def ensure_writable(*targets: Path | None) -> None:
    """Create or open every output file now, so a run never pays for model calls it cannot save."""
    for target in targets:
        if target is None:
            continue
        try:
            target.parent.mkdir(parents=True, exist_ok=True)
            with target.open("a", encoding="utf-8"):
                pass
        except OSError as error:
            print(
                f"leetkob-check: cannot write {target} ({error.strerror}); run docker with "
                '--user "$(id -u):$(id -g)" or make the directory writable',
                file=sys.stderr,
            )
            raise SystemExit(2) from error


def main(argv: Sequence[str] | None = None) -> int:
    args = parse_args(argv)
    data: Path = args.data
    out: Path = args.out
    if not (data / "problems").is_dir() or not (data / "solutions").is_dir():
        print(f"leetkob-check: {data} has no problems/ and solutions/ folders", file=sys.stderr)
        raise SystemExit(2)

    ensure_writable(out, args.call_log)
    ends_at = time.monotonic() + args.deadline
    todo = pairs(data)
    judge = semantic_judge(args)
    cap = cost_cap_from_env()
    gates = {pair.solution.split("/", 1)[0]: MemoryGate(cap) for pair in todo}

    def run(pair: Pair) -> Judgement:
        gate = gates[pair.solution.split("/", 1)[0]]
        return decide(pair, judge, ends_at, args.deadline, gate)

    with ThreadPoolExecutor(max_workers=args.concurrency) as pool:
        decided = list(pool.map(run, todo))

    out.parent.mkdir(parents=True, exist_ok=True)
    with out.open("w", encoding="utf-8", newline="\n") as handle:
        for pair, judgement in zip(todo, decided, strict=True):
            row = {
                "solution": pair.solution,
                "constraint": pair.constraint.id,
                "verdict": judgement.result.verdict,
                "evidence": [{"line": e.line, "text": e.text} for e in judgement.result.evidence],
            }
            handle.write(json.dumps(row, ensure_ascii=False) + "\n")
    if args.call_log is not None:
        log: Path = args.call_log
        log.parent.mkdir(parents=True, exist_ok=True)
        with log.open("w", encoding="utf-8", newline="\n") as handle:
            for pair, judgement in zip(todo, decided, strict=True):
                entry: dict[str, object] = {
                    "solution": pair.solution,
                    "constraint": pair.constraint.id,
                }
                entry |= judgement.call
                entry["verdict"] = judgement.result.verdict
                entry["reason"] = judgement.result.reason
                handle.write(json.dumps(entry, ensure_ascii=False) + "\n")
    cut = sum(1 for j in decided if j.call.get("decided_by") == "deadline")
    if cut:
        print(
            f"leetkob-check: deadline of {args.deadline:g} s reached; "
            f"{cut} semantic pairs are unsure without a model call",
            file=sys.stderr,
        )
    capped = sum(1 for j in decided if j.call.get("decided_by") == "cost_cap")
    if capped:
        print(
            f"leetkob-check: cost cap of {cap:g} USD per problem reached; "
            f"{capped} semantic pairs are unsure without a model call",
            file=sys.stderr,
        )
    print(f"leetkob-check: wrote {len(todo)} predictions to {out}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
