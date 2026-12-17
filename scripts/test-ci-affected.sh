#!/usr/bin/env bash
# Tests scripts/ci-affected.sh with the real .github/ci-services.json in a temporary Git
# repository, and the SERVICES variable of the Makefile. Runs no lint, build or test.
#   scripts/test-ci-affected.sh
set -u

root=$(cd "$(dirname "$0")/.." && pwd)
affected=$root/scripts/ci-affected.sh
config=$root/.github/ci-services.json
tmp=$(mktemp -d)
trap 'rm -r "$tmp"' EXIT
repo=$tmp/repo
failures=0
all="backend checker frontend"

check() { # NAME EXPECTED ACTUAL
  if [ "$2" = "$3" ]; then
    echo "ok   $1"
  else
    echo "FAIL $1: expected '$2', got '$3'"
    failures=$((failures + 1))
  fi
}
git_c() { git -C "$repo" -c user.name=test -c user.email=test@example.invalid -c commit.gpgsign=false "$@"; }
output() { sed -n "s/^$1=//p" "$tmp/out" | tail -n 1; }

list() { # EVENT BASE HEAD
  : > "$tmp/out"
  (cd "$repo" && EVENT=$1 BASE_SHA=$2 HEAD_SHA=$3 GITHUB_OUTPUT=$tmp/out "$affected" list) > "$tmp/log" 2>&1
}
expect() { # NAME SERVICES SANDBOX
  check "$1: services" "$2" "$(output services)"
  check "$1: sandbox" "$3" "$(output sandbox)"
}
start() { git_c checkout -q --detach "$base"; }
change() { # FILE...
  local f
  start
  for f in "$@"; do
    mkdir -p "$repo/$(dirname "$f")"
    echo changed >> "$repo/$f"
    git_c add -- "$f"
  done
  git_c commit -q -m change
  list pull_request "$base" HEAD
}

git init -q "$repo"
for f in backend/src/A.java checker/src/a.py frontend/src/a.ts sandbox/supervise.py eval/dev/labels.jsonl \
  docs/a.md AI-LOG.md; do
  mkdir -p "$repo/$(dirname "$f")"
  # Enough distinct lines for Git to recognise a moved file as a rename.
  for i in 1 2 3 4 5 6 7 8; do echo "$f line $i"; done > "$repo/$f"
done
git_c add -- .
git_c commit -q -m base
base=$(git_c rev-parse HEAD)

echo "== one service"
change backend/src/A.java;                expect "backend source" backend true
change checker/src/a.py;                  expect "checker source" checker false
change frontend/src/a.ts;                 expect "frontend source" frontend false

echo "== inputs shared between services"
change backend/src/main/resources/db/migration/V99__x.sql
expect "migration" "backend checker" true
change sandbox/supervise.py;              expect "sandbox image" checker true
change eval/dev/labels.jsonl;             expect "eval/dev" "checker frontend" false
change eval/own/labels.jsonl;             expect "eval/own" checker false
change frontend/.nvmrc;                   expect "Node.js version" "checker frontend" false
change docs/design-system/tokens.json;    expect "docs/design-system" frontend false
change deploy/security-headers.conf;      expect "security headers" frontend false
change checker/src/a.py frontend/src/a.ts; expect "two services" "checker frontend" false

echo "== ignored"
change AI-LOG.md;                         expect "only AI-LOG.md" none false
check "only AI-LOG.md: empty matrix" "[]" "$(output matrix)"
change docs/pa4/x.md "docs/ghi chú.md";   expect "only docs" none false
change AI-LOG.md backend/src/A.java;      expect "AI-LOG.md and backend" backend true

echo "== everything"
for f in docs/contract/api.md Makefile .github/workflows/ci.yml .github/ci-services.json scripts/x.sh \
  deploy/docker-compose.yml .gitattributes new-service/a.go backendx/a.java load/README.md; do
  change "$f";                            expect "$f" "$all" true
done
change AI-LOG.md docs/contract/api.md;    expect "contract next to an ignored file" "$all" true
grep -qF "docs/contract/api.md" "$tmp/log"
check "the log names the file that runs everything" 0 $?
list pull_request 0000000000000000000000000000000000000001 HEAD
expect "diff error" "$all" true
list pull_request "$base" "$base";        expect "empty diff" "$all" true
change AI-LOG.md
for event in push workflow_dispatch; do # push: main and tags
  list "$event" "$base" HEAD;             expect "$event event" "$all" true
done
list push "" "";                          expect "push without pull request commits" "$all" true

echo "== files that leave a service"
start
mkdir -p "$repo/frontend/src"
git_c mv checker/src/a.py frontend/src/a.py
git_c commit -q -m move
list pull_request "$base" HEAD;           expect "moved from checker to frontend" "checker frontend" false
start
git_c mv backend/src/A.java docs/A.java
git_c commit -q -m move
list pull_request "$base" HEAD;           expect "moved from backend to docs" backend true
start
git_c rm -q checker/src/a.py
git_c commit -q -m delete
list pull_request "$base" HEAD;           expect "deleted from checker" checker false

echo "== log and matrix"
change checker/src/a.py
for text in "run  checker" "skip backend" "skip frontend" "skip sandbox" "checker/src/a.py"; do
  grep -qF "$text" "$tmp/log"
  check "the log shows '$text'" 0 $?
done
check "matrix of one service" '["checker"]' \
  "$(node -p 'JSON.stringify(JSON.parse(process.argv[1]).map((m) => m.service))' "$(output matrix)")"
check "sparse checkout of checker" \
  "/checker/ /eval/ /sandbox/ /backend/src/main/resources/db/migration/ /frontend/.nvmrc /Makefile /.github/ /scripts/" \
  "$(node -p 'JSON.parse(process.argv[1])[0].paths.replaceAll("\n", " ")' "$(output matrix)")"

echo "== gate of the required check test"
gate() { AFFECTED=$1 SERVICES=$2 TESTS=$3 "$affected" gate > /dev/null 2>&1; echo $?; }
check "every leg passed" 0 "$(gate success "$all" success)"
check "one service passed" 0 "$(gate success checker success)"
check "no service, matrix skipped" 0 "$(gate success none skipped)"
check "a leg failed" 1 "$(gate success checker failure)"
check "legs cancelled" 1 "$(gate success checker cancelled)"
check "legs skipped although a service is affected" 1 "$(gate success checker skipped)"
check "affected failed" 1 "$(gate failure "" skipped)"
check "affected failed after it wrote its output" 1 "$(gate failure none skipped)"
check "affected cancelled" 1 "$(gate cancelled "" skipped)"
check "no service list" 1 "$(gate success "" skipped)"
check "no service but legs failed" 1 "$(gate success none failure)"

echo "== configuration"
while read -r path; do
  [ -n "$(git -C "$root" ls-files -- "$path" | head -n 1)" ]
  check "declared path exists: $path" 0 $?
done < <(node -e '
  const c = JSON.parse(require("node:fs").readFileSync(process.argv[1], "utf8"));
  const paths = [...Object.values(c.services), ...Object.values(c.jobs)].flatMap((s) => s.inputs);
  console.log([...new Set([...paths, ...c.ignored.except])].join("\n"));' "$config")

echo "== Makefile"
mk() { (cd "$root" && env -u MAKEFLAGS -u MAKELEVEL -u SERVICES make -n "$@") > "$tmp/make" 2>&1; echo $?; }
ran() { grep -oE '>> (backend|checker|frontend):' "$tmp/make" | sort -u | sed 's/>> //; s/://' | paste -sd ' '; }
check "default: exit code" 0 "$(mk test)"
check "default: the services of ci-services.json" \
  "$(node -p 'Object.keys(JSON.parse(require("node:fs").readFileSync(process.argv[1], "utf8")).services).sort().join(" ")' "$config")" "$(ran)"
check "one service: exit code" 0 "$(mk test SERVICES=checker)"
check "one service" checker "$(ran)"
check "two services: exit code" 0 "$(mk lint 'SERVICES=backend frontend')"
check "two services" "backend frontend" "$(ran)"
check "none: exit code" 0 "$(mk test SERVICES=none)"
check "none runs nothing" "" "$(ran)"
for bad in "" " " "backen" "backend typo" "none backend"; do
  [ "$(mk test "SERVICES=$bad")" != 0 ]
  check "SERVICES='$bad' is refused" 0 $?
done
(cd "$root" && env -u MAKEFLAGS -u MAKELEVEL SERVICES= make -n test) > /dev/null 2>&1
[ $? != 0 ]
check "an empty SERVICES in the environment is refused" 0 $?

if [ "$failures" -ne 0 ]; then
  echo "$failures check(s) failed"
  exit 1
fi
echo "all checks passed"
