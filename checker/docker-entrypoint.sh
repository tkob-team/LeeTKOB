#!/bin/sh
# Choose the process with the first argument:
#   worker [options]   leetkob-check-worker
#   check [options]    leetkob-check
#   [options]          leetkob-check (default, so `--data ... --out ...` keeps working)
# Both processes receive GEMINI_API_KEY, so a held-out run can call the model with
# `docker run --env-file marking.env`. With MODEL_OFF=1 the checker command never needs the
# key, so it is removed before leetkob-check starts.
set -eu
case "${1:-}" in
  worker)
    shift
    exec /app/.venv/bin/leetkob-check-worker "$@"
    ;;
  check)
    shift
    ;;
esac
if [ "${MODEL_OFF:-}" = "1" ]; then
  unset GEMINI_API_KEY
fi
exec /app/.venv/bin/leetkob-check "$@"
