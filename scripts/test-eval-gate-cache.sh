#!/usr/bin/env bash
# Tests scripts/eval-gate-decide.sh in a temporary Git repository. Never calls the model.
#   scripts/test-eval-gate-cache.sh
set -u

root=$(cd "$(dirname "$0")/.." && pwd)
gate=$root/scripts/eval-gate-decide.sh
tmp=$(mktemp -d)
trap 'rm -r "$tmp"' EXIT
repo=$tmp/repo
record=$tmp/record.json
run_url=https://github.com/example/repo/actions/runs/123
failures=0

check() { # NAME EXPECTED ACTUAL
  if [ "$2" = "$3" ]; then
    echo "ok   $1"
  else
    echo "FAIL $1: expected '$2', got '$3'"
    failures=$((failures + 1))
  fi
}
check_differs() { # NAME OLD NEW
  if [ -n "$3" ] && [ "$2" != "$3" ]; then
    echo "ok   $1"
  else
    echo "FAIL $1: the key did not change ('$3')"
    failures=$((failures + 1))
  fi
}

git_c() { git -C "$repo" -c user.name=test -c user.email=test@example.invalid -c commit.gpgsign=false "$@"; }
head_sha() { git_c rev-parse HEAD; }
key() { (cd "$repo" && "$gate" key 2>/dev/null); }
output() { sed -n "s/^$1=//p" "$tmp/out" | tail -n 1; }

# Starts a branch from the base commit, changes one file and commits it.
change() { # FILE
  git_c checkout -q --detach "$base"
  mkdir -p "$repo/$(dirname "$1")"
  echo changed >> "$repo/$1"
  git_c add -- "$1"
  git_c commit -q -m "change $1"
}
scope() { # EVENT REF
  : > "$tmp/out"
  (cd "$repo" && EVENT=$1 REF=$2 BASE_SHA=$base HEAD_SHA=$(head_sha) GITHUB_OUTPUT=$tmp/out \
    "$gate" scope) > "$tmp/log" 2>&1 || echo "scope exited with an error" >> "$tmp/out"
}
# The whole decision: scope, then the record check with whatever the cache step restored.
decide() { # EVENT REF
  scope "$1" "$2"
  local run reason lookup key
  run=$(output run) reason=$(output reason) lookup=$(output lookup) key=$(output key)
  : > "$tmp/out"
  (cd "$repo" && EVENT=$1 RUN=$run REASON=$reason LOOKUP=$lookup KEY=$key RECORD=$record \
    GITHUB_OUTPUT=$tmp/out "$gate" decide) > "$tmp/log" 2>&1 || echo "run=error" >> "$tmp/out"
}
write_record() { # KEY: a record made by the script itself from two passing summaries
  mkdir -p "$tmp/eval/dev" "$tmp/eval/own"
  echo '{"pass":true,"recall":0.975,"wrongful":0,"unsure":2,"pairs":80}' > "$tmp/eval/dev/summary.json"
  echo '{"pass":true,"recall":1,"wrongful":0,"unsure":1,"pairs":40}' > "$tmp/eval/own/summary.json"
  KEY=$1 RUN_URL=$run_url RUN_ATTEMPT=1 SHA=$(head_sha) "$gate" record "$tmp/eval" "$record"
}
edit_record() { # JAVASCRIPT
  node -e 'const fs = require("node:fs"); const [p, code] = process.argv.slice(1);
    const r = JSON.parse(fs.readFileSync(p, "utf8")); new Function("r", code)(r);
    fs.writeFileSync(p, JSON.stringify(r));' "$record" "$1"
}

git init -q "$repo"
for f in checker/a.py eval/dev/labels.jsonl eval/own/labels.jsonl scripts/ci-eval-gate.sh \
  scripts/eval-cost-summary.mjs scripts/eval-gate-decide.sh .github/workflows/ci.yml \
  frontend/.nvmrc docs/a.md; do
  mkdir -p "$repo/$(dirname "$f")"
  echo base > "$repo/$f"
done
git_c add -- .
git_c commit -q -m base
base=$(head_sha)
base_key=$(key)

echo "== key"
[[ $base_key =~ ^eval-pass-v1-[0-9a-f]{64}$ ]]
check "the key has the documented format" 0 $?
change docs/a.md
check "a docs change keeps the key" "$base_key" "$(key)"
for f in checker/a.py eval/dev/labels.jsonl eval/own/labels.jsonl scripts/ci-eval-gate.sh \
  scripts/eval-cost-summary.mjs scripts/eval-gate-decide.sh .github/workflows/ci.yml frontend/.nvmrc; do
  change "$f"
  check_differs "a change of $f changes the key" "$base_key" "$(key)"
done

echo "== pull request"
change docs/a.md
decide pull_request refs/pull/1/merge
check "docs only: no model run" false "$(output run)"
check "docs only: reason" unchanged "$(output reason)"
for f in checker/a.py eval/dev/labels.jsonl eval/own/labels.jsonl scripts/ci-eval-gate.sh \
  scripts/eval-cost-summary.mjs scripts/eval-gate-decide.sh .github/workflows/ci.yml; do
  change "$f"
  decide pull_request refs/pull/1/merge
  check "$f changed, no record: full run" true "$(output run)"
done

git_c checkout -q --detach "$base"
git_c mv checker/a.py docs/a.py
git_c commit -q -m "move a file out of checker/"
scope pull_request refs/pull/1/merge
check "file moved out of checker/: full run" true "$(output run)"

change checker/a.py
pr_key=$(key)
write_record "$pr_key"
check "record written" 0 $?
decide pull_request refs/pull/1/merge
check "valid record: no model run" false "$(output run)"
check "valid record: reason" cached "$(output reason)"
for text in "$run_url" "recall 97.5%" "wrongful 0" "unsure 2/80" "unsure 1/40"; do
  grep -qF "$text" "$tmp/log"
  check "valid record: the log shows $text" 0 $?
done

change_docs_on_top() { echo more >> "$repo/docs/a.md"; git_c commit -q -am "docs on top"; }
change_docs_on_top
decide pull_request refs/pull/1/merge
check "docs commit on top of a passed run: cached" cached "$(output reason)"

for bad in 'r.key = "eval-pass-v1-other"' 'r.status = "failed"' 'delete r.status' \
  'delete r.summary.own' 'r.run_url = "x\nrun=false"'; do
  write_record "$pr_key"
  edit_record "$bad"
  decide pull_request refs/pull/1/merge
  check "record with $bad: full run" true "$(output run)"
done
echo '{"key":' > "$record"
decide pull_request refs/pull/1/merge
check "truncated record: full run" true "$(output run)"

git_c rm -q frontend/.nvmrc
git_c commit -q -m "remove a key path"
write_record "$pr_key"
decide pull_request refs/pull/1/merge
check "key cannot be computed: full run" true "$(output run)"
scope pull_request refs/pull/1/merge
check "key cannot be computed: no cache lookup" false "$(output lookup)"

echo "== other events (a valid record is present)"
change checker/a.py
write_record "$pr_key"
for event in "push refs/tags/pa5" "workflow_dispatch refs/heads/main"; do
  # shellcheck disable=SC2086
  decide $event
  check "$event: full run" true "$(output run)"
  # shellcheck disable=SC2086
  scope $event
  check "$event: no cache lookup" false "$(output lookup)"
  check "$event: no key to save" "" "$(output key)"
done
decide push refs/heads/main
check "push to main: no model run" false "$(output run)"
check "push to main: reason" main "$(output reason)"
scope push refs/heads/main
check "push to main: no cache lookup" false "$(output lookup)"

echo "== record"
mv "$record" "$record.old"
echo '{"pass":false,"recall":0.5,"wrongful":0,"unsure":0,"pairs":40}' > "$tmp/eval/own/summary.json"
KEY=$pr_key RUN_URL=$run_url RUN_ATTEMPT=1 SHA=$(head_sha) "$gate" record "$tmp/eval" "$record" 2>/dev/null
check "a failed summary is refused" 1 $?
[ ! -e "$record" ]
check "a failed summary writes no record" 0 $?

echo "== workflow"
# actions/cache hashes the path into the cache version: save and restore must use the same text.
check "save and restore use one path" 2 \
  "$(grep -cE '^ +path: eval-gate-cache/record\.json$' "$root/.github/workflows/ci.yml")"

if [ "$failures" -ne 0 ]; then
  echo "$failures check(s) failed"
  exit 1
fi
echo "all checks passed"
