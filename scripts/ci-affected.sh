#!/usr/bin/env bash
# Decides which services CI checks. The inputs of every service are declared in
# .github/ci-services.json; see docs/decisions/0004-affected-services.md.
# Run from the repository root; tested by scripts/test-ci-affected.sh.
#   list   print what runs and why; write services, sandbox and matrix to $GITHUB_OUTPUT
#          (EVENT BASE_SHA HEAD_SHA). Every doubt runs everything.
#   gate   result of the required check `test` (AFFECTED SERVICES TESTS)
set -u

config=$(cd "$(dirname "$0")/.." && pwd)/.github/ci-services.json

list() {
  local changed everything=''
  changed=$(mktemp) || return 1
  # shellcheck disable=SC2064
  trap "rm '$changed'" EXIT
  if [ "${EVENT:-}" != pull_request ]; then
    everything="event ${EVENT:-unknown} is not a pull request"
  # Three dots: the changes of the pull request itself since the merge base. Without rename
  # detection a moved file counts for the service it left as well as for the one it entered.
  elif ! git diff --no-renames --name-only -z "${BASE_SHA:-}...${HEAD_SHA:-}" > "$changed"; then
    everything="cannot diff ${BASE_SHA:-}...${HEAD_SHA:-}"
  elif [ ! -s "$changed" ]; then
    everything='the diff is empty'
  fi
  node - "$config" "$changed" "$everything" <<'JS'
const { appendFileSync, readFileSync } = require('node:fs');
const [configPath, changedPath, reason] = process.argv.slice(2);
const config = JSON.parse(readFileSync(configPath, 'utf8'));
const { services, jobs, ignored } = config;
// Files every test leg gets besides its declared inputs.
const common = ['Makefile', '.github/', 'scripts/'];

const matches = (file, input) => {
  if (input === '/*.md') return !file.includes('/') && file.endsWith('.md');
  return input.endsWith('/') ? file.startsWith(input) : file === input;
};
const any = (file, inputs) => inputs.some((input) => matches(file, input));

const units = Object.entries({ ...services, ...jobs });
const because = new Map(units.map(([name]) => [name, []]));
const skipped = [];
let everything = reason;
if (!everything) {
  for (const file of readFileSync(changedPath, 'utf8').split('\0').filter(Boolean)) {
    const hit = units.filter(([, unit]) => any(file, unit.inputs));
    for (const [name] of hit) because.get(name).push(file);
    if (hit.length) continue;
    if (any(file, ignored.inputs) && !any(file, ignored.except)) skipped.push(file);
    else everything ||= `${JSON.stringify(file)} belongs to no service`;
  }
}

const short = (files) =>
  files.slice(0, 5).map((f) => JSON.stringify(f)).join(', ') + (files.length > 5 ? ` and ${files.length - 5} more` : '');
if (everything) console.log(`run everything: ${everything}`);
else if (skipped.length) console.log(`no service needs: ${short(skipped)}`);
const runs = (name) => Boolean(everything) || because.get(name).length > 0;
for (const [name] of units) {
  if (!runs(name)) console.log(`skip ${name}: none of its inputs changed`);
  else console.log(`run  ${name}${everything ? '' : `: ${short(because.get(name))}`}`);
}

const names = Object.keys(services).filter(runs);
const matrix = names.map((service) => ({
  service,
  paths: [...services[service].inputs, ...common].map((path) => `/${path}`).join('\n'),
}));
const outputs = {
  services: names.join(' ') || 'none',
  matrix: JSON.stringify(matrix),
  ...Object.fromEntries(Object.keys(jobs).map((job) => [job, String(runs(job))])),
};
const text = Object.entries(outputs).map(([key, value]) => `${key}=${value}\n`).join('');
appendFileSync(process.env.GITHUB_OUTPUT || '/dev/stdout', text);
JS
}

gate() {
  echo "affected: ${AFFECTED:-unknown} (services: ${SERVICES:-unknown}); test legs: ${TESTS:-unknown}"
  if [ "${AFFECTED:-}" != success ]; then
    echo "::error title=test::the affected job did not succeed (${AFFECTED:-unknown})"
    return 1
  fi
  if [ "${SERVICES:-}" = none ] && [ "${TESTS:-}" = skipped ]; then
    echo "no service is affected, nothing to test"
    return 0
  fi
  if [ -n "${SERVICES:-}" ] && [ "$SERVICES" != none ] && [ "${TESTS:-}" = success ]; then
    echo "every affected service passed: $SERVICES"
    return 0
  fi
  echo "::error title=test::the test legs are ${TESTS:-unknown} for services: ${SERVICES:-unknown}"
  return 1
}

case "${1:-}" in
  list) list ;;
  gate) gate ;;
  *) echo "usage: $0 list|gate" >&2; exit 2 ;;
esac
