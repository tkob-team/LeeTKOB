#!/usr/bin/env bash
# CI eval gate: run the checker with the real model on eval/dev and eval/own, score both with
# eval/dev/eval.mjs, and fail on any non-zero exit code. Run from the repository root.
#   GEMINI_API_KEY=... GEMINI_MODEL=... scripts/ci-eval-gate.sh [OUT_DIR] [DEADLINE_SECONDS]
set -u

# The key comes from EVAL_KEY_PR (pull_request) or EVAL_KEY_RELEASE (tag pa*, workflow_dispatch);
# the workflow fills only the one for its event. GEMINI_API_KEY is also accepted for local runs.
GEMINI_API_KEY=${EVAL_KEY_PR:-${EVAL_KEY_RELEASE:-${GEMINI_API_KEY:-}}}
export GEMINI_API_KEY

if [ -z "$GEMINI_API_KEY" ]; then
  echo "::error title=eval gate::eval gate needs GEMINI_API_KEY; PRs from forks cannot run it"
  echo "eval gate needs GEMINI_API_KEY; PRs from forks cannot run it" >&2
  exit 1
fi
if [ "${1:-}" = "--check-key" ]; then
  echo "model key present"
  exit 0
fi
if [ -z "${GEMINI_MODEL:-}" ]; then
  echo "::error title=eval gate::eval gate needs GEMINI_MODEL" >&2
  exit 1
fi

out=${1:-eval-out}
deadline=${2:-900}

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
  if grep -q '"outcome": "quota_exhausted"' "$dir/calls.jsonl" 2>/dev/null; then
    echo "::error title=eval gate::daily model quota exhausted, rerun after 15:00 VN"
    echo "daily model quota exhausted, rerun after 15:00 VN"
    status=1
  fi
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
