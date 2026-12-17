#!/usr/bin/env bash
# Decides whether the CI eval gate calls the model. See docs/decisions/0003-eval-gate-cache.md.
# Run from the repository root; tested by scripts/test-eval-gate-cache.sh.
#   key                      print the cache key of the content at HEAD
#   scope                    does this event and diff need the eval? (EVENT REF BASE_SHA HEAD_SHA)
#   decide                   can a cached PASS replace the run? (EVENT RUN REASON LOOKUP KEY RECORD)
#   record EVAL_OUT RECORD   write the PASS record after a green run (KEY RUN_URL RUN_ATTEMPT SHA)
# scope and decide write their outputs to $GITHUB_OUTPUT. Every doubt ends in a full run.
set -u

# Everything that can change the result of the eval. A path missing at HEAD means no key.
key_paths=(checker eval/dev eval/own scripts/ci-eval-gate.sh scripts/eval-cost-summary.mjs
  scripts/eval-gate-decide.sh .github/workflows frontend/.nvmrc)
pattern='^(checker/|eval/(dev|own)/|\.github/workflows/|scripts/(ci-eval-gate\.sh|eval-cost-summary\.mjs|eval-gate-decide\.sh)$)'

output() { echo "$1=$2" >> "${GITHUB_OUTPUT:-/dev/stdout}"; }

compute_key() {
  local path object lines='' sum
  for path in "${key_paths[@]}"; do
    if ! object=$(git rev-parse --verify --quiet "HEAD:$path"); then
      echo "cannot hash $path at HEAD" >&2
      return 1
    fi
    lines+="$path $object"$'\n'
  done
  sum=$(printf '%s' "$lines" | sha256sum) || return 1
  sum=${sum%% *}
  [[ $sum =~ ^[0-9a-f]{64}$ ]] || return 1
  echo "eval-pass-v1-$sum"
}

scope() {
  local run=true reason=ran lookup=false key='' changed
  if [ "$EVENT" = pull_request ]; then
    # Three dots: the changes of the pull request itself since the merge base.
    # Without rename detection a file moved out of checker/ still counts as a checker change.
    if ! changed=$(git diff --no-renames --name-only "$BASE_SHA...$HEAD_SHA"); then
      echo "cannot diff $BASE_SHA...$HEAD_SHA: full eval run"
    elif ! grep -Eq "$pattern" <<< "$changed"; then
      echo "no checker or eval change, model run skipped"
      run=false reason=unchanged
    elif key=$(compute_key); then
      echo "this pull request changes the checker, the eval or its workflow: looking for a PASS of $key"
      lookup=true
    else
      key=''
      echo "this pull request changes the checker, the eval or its workflow, and no key can be computed: full eval run"
    fi
  elif [ "$EVENT" = push ] && [ "$REF" = refs/heads/main ]; then
    echo "main push: gated in its pull request, model run skipped"
    run=false reason=main
  else
    echo "event $EVENT on $REF: full eval run, the cache is not used"
  fi
  output run "$run"
  output reason "$reason"
  output lookup "$lookup"
  output key "$key"
}

# Prints the result of a valid record on one line; fails when the record cannot be trusted.
read_record() {
  node - "$RECORD" "$KEY" <<'JS'
const { readFileSync } = require('node:fs');
const [path, key] = process.argv.slice(2);
try {
  const r = JSON.parse(readFileSync(path, 'utf8'));
  if (r.key !== key) throw new Error('the key does not match');
  if (r.status !== 'passed') throw new Error('the status is not passed');
  if (!/^https:\/\/github\.com\/[\w.-]+\/[\w.-]+\/actions\/runs\/\d+$/.test(r.run_url)) throw new Error('no run URL');
  const sets = ['dev', 'own'].map((name) => {
    const s = r.summary[name];
    if (![s.recall, s.wrongful, s.unsure, s.pairs].every(Number.isFinite)) throw new Error(`bad summary of ${name}`);
    return `eval/${name}: recall ${(s.recall * 100).toFixed(1)}%, wrongful ${s.wrongful}, unsure ${s.unsure}/${s.pairs}`;
  });
  console.log(`${sets.join('; ')}; original run: ${r.run_url}`);
} catch (e) {
  console.error(`record rejected: ${e.message}`);
  process.exit(1);
}
JS
}

decide() {
  local run=${RUN:-true} reason=${REASON:-ran} detail=''
  if [ "$EVENT" = pull_request ] && [ "${LOOKUP:-}" = true ] && [ -n "${KEY:-}" ]; then
    run=true reason=ran
    if [ ! -f "$RECORD" ]; then
      echo "no PASS recorded for $KEY: full eval run"
    elif detail=$(read_record); then
      echo "this exact content already passed, model run skipped ($KEY)"
      echo "$detail"
      run=false reason=cached
    else
      detail=''
      echo "the record of $KEY is not valid: full eval run"
    fi
  fi
  output run "$run"
  output reason "$reason"
  output detail "$detail"
}

record() { # EVAL_OUT RECORD
  mkdir -p "$(dirname "$2")" || return 1
  node - "$1" "$2" <<'JS'
const { readFileSync, writeFileSync } = require('node:fs');
const [evalOut, path] = process.argv.slice(2);
const { KEY, RUN_URL, RUN_ATTEMPT, SHA } = process.env;
const summary = {};
for (const name of ['dev', 'own']) {
  summary[name] = JSON.parse(readFileSync(`${evalOut}/${name}/summary.json`, 'utf8'));
  if (summary[name].pass !== true) {
    console.error(`eval/${name} did not pass: no record`);
    process.exit(1);
  }
}
const record = {
  key: KEY, status: 'passed', run_url: RUN_URL, run_attempt: Number(RUN_ATTEMPT), sha: SHA,
  recorded_at: new Date().toISOString(), summary,
};
writeFileSync(path, JSON.stringify(record, null, 2) + '\n');
console.log(`PASS recorded for ${KEY}`);
JS
}

case "${1:-}" in
  key) compute_key ;;
  scope) scope ;;
  decide) decide ;;
  record) record "$2" "$3" ;;
  *) echo "usage: $0 key|scope|decide|record EVAL_OUT RECORD" >&2; exit 2 ;;
esac
