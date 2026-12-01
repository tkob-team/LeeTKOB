#!/usr/bin/env bash
# CI eval gate: run the checker with the real model on eval/dev and eval/own, score both with
# eval/dev/eval.mjs, and fail on any non-zero exit code. Run from the repository root.
#   GEMINI_API_KEY=... GEMINI_MODEL=... scripts/ci-eval-gate.sh [OUT_DIR] [DEADLINE_SECONDS]
set -u

out=${1:-eval-out}
deadline=${2:-900}

if [ -z "${GEMINI_API_KEY:-}" ]; then
  echo "::error title=eval gate::eval gate needs GEMINI_API_KEY; PRs from forks cannot run it"
  echo "eval gate needs GEMINI_API_KEY; PRs from forks cannot run it" >&2
  exit 1
fi
if [ -z "${GEMINI_MODEL:-}" ]; then
  echo "::error title=eval gate::eval gate needs GEMINI_MODEL" >&2
  exit 1
fi

mkdir -p "$out"
out=$(cd "$out" && pwd)
status=0

for set in dev own; do
  dir=$out/$set
  mkdir -p "$dir"
  start=$(date +%s)
  echo "::group::checker on eval/$set"
  (cd checker && uv run --locked leetkob-check --data "../eval/$set" --out "$dir/predictions.jsonl" \
    --call-log "$dir/calls.jsonl" --no-fallback --deadline "$deadline")
  rc=$?
  echo "::endgroup::"
  echo $(( $(date +%s) - start )) > "$dir/seconds.txt"
  if [ "$rc" -ne 0 ]; then
    echo "::error title=eval gate::leetkob-check on eval/$set exited with $rc"
    status=1
    continue
  fi
  node eval/dev/eval.mjs --data "eval/$set" --predictions "$dir/predictions.jsonl" \
    --json "$dir/summary.json" | tee "$dir/eval-report.txt"
  rc=${PIPESTATUS[0]}
  if [ "$rc" -ne 0 ]; then
    echo "::error title=eval gate::eval.mjs on eval/$set exited with $rc"
    status=1
  fi
done

echo
echo "== Cost and time of this run =="
node scripts/eval-cost-summary.mjs "eval/dev=$out/dev/calls.jsonl" "eval/own=$out/own/calls.jsonl"

if [ "$status" -ne 0 ]; then
  echo "eval gate FAILED"
fi
exit "$status"
