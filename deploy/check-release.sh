#!/bin/sh
# Proves deploy/release.sh without Docker or a VM: it runs a copy of the script in a temporary
# repository with fake `docker` and `git` commands that record what they are asked to do and
# answer /api/version with the commit of the images that were last started.
#
#   sh deploy/check-release.sh
#
# Checks: the first release keeps the images that ran before as `pre-release`; a release builds
# with GIT_SHA and BUILT_AT, tags the images with the commit and records the previous one;
# rollback starts the previous tag without building; a wrong /api/version answer fails without
# changing the recorded state; uncommitted changes and a missing previous release are refused.
set -eu

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -r "$work"' EXIT

mkdir -p "$work/repo/deploy" "$work/bin" "$work/fake"
cp "$here/release.sh" "$work/repo/deploy/release.sh"
fake=$work/fake

# git: HEAD is the content of fake/head; fake/dirty makes `git diff --quiet` fail.
cat >"$work/bin/git" <<'EOF'
#!/bin/sh
case "$1" in
  rev-parse) cat "$FAKE/head" ;;
  diff) [ ! -f "$FAKE/dirty" ] ;;
  *) echo "fake git: unexpected $*" >&2; exit 2 ;;
esac
EOF

# docker: images are files under fake/images; `up` records LEETKOB_TAG as the running tag;
# `exec ... /api/version` answers the running tag (or fake/answer when present).
cat >"$work/bin/docker" <<'EOF'
#!/bin/sh
echo "docker $* LEETKOB_TAG=${LEETKOB_TAG:-} GIT_SHA=${GIT_SHA:-} BUILT_AT=${BUILT_AT:-}" >>"$FAKE/calls"
images="leetkob-api leetkob-judge-worker leetkob-sandbox-proxy leetkob-checker leetkob-web"
case "$1 $2" in
  "image inspect") [ -f "$FAKE/images/$3" ] ;;
  "image tag") [ -f "$FAKE/images/$3" ] && cp "$FAKE/images/$3" "$FAKE/images/$4" ;;
  "compose -f")
    shift 3
    case "$*" in
      "--profile build build")
        for i in $images; do echo "$GIT_SHA" >"$FAKE/images/$i:$LEETKOB_TAG"; done ;;
      "up -d --no-build") echo "$LEETKOB_TAG" >"$FAKE/running" ;;
      *"/api/version")
        if [ -f "$FAKE/answer" ]; then c=$(cat "$FAKE/answer"); else c=$(cat "$FAKE/running"); fi
        printf '{"commit":"%s","builtAt":"2026-12-21T03:04:05Z"}' "$c" ;;
      *"http://127.0.0.1/") true ;;
      *) echo "fake docker: unexpected compose $*" >&2; exit 2 ;;
    esac ;;
  *) echo "fake docker: unexpected $*" >&2; exit 2 ;;
esac
EOF
chmod +x "$work/bin/git" "$work/bin/docker"

status=0
pass() { echo "ok   $1"; }
bad() {
  echo "FAIL $1" >&2
  status=1
}
expect() { # description, command...
  d=$1
  shift
  if "$@"; then pass "$d"; else bad "$d"; fi
}
run() { # release.sh arguments; output in fake/out, exit code in $rc
  rc=0
  PATH="$work/bin:$PATH" FAKE=$fake RELEASE_WAIT_SECONDS=0 \
    sh "$work/repo/deploy/release.sh" "$@" >"$fake/out" 2>&1 || rc=$?
}
state_is() { # current previous
  [ "$(cat "$work/repo/deploy/release.state")" = "$(printf 'current=%s\nprevious=%s' "$1" "$2")" ]
}
image_is() { # image:tag commit
  [ "$(cat "$fake/images/$1")" = "$2" ]
}

A=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
B=bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb
C=cccccccccccccccccccccccccccccccccccccccc

# The VM runs images built before release.sh, tagged latest only.
mkdir "$fake/images"
for i in leetkob-api leetkob-judge-worker leetkob-sandbox-proxy leetkob-checker leetkob-web; do
  echo old >"$fake/images/$i:latest"
done

echo "$A" >"$fake/head"
run
expect "first release succeeds" [ "$rc" -eq 0 ]
expect "build gets GIT_SHA, BUILT_AT and the commit tag" \
  grep -Eq "compose .* build LEETKOB_TAG=$A GIT_SHA=$A BUILT_AT=[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9:]{8}Z" "$fake/calls"
expect "started with the commit tag" grep -q "up -d --no-build LEETKOB_TAG=$A" "$fake/calls"
expect "the images that ran before are kept as pre-release" image_is leetkob-web:pre-release old
expect "latest now points at the release" image_is leetkob-api:latest "$A"
expect "state records the release and pre-release" state_is "$A" pre-release

echo "$B" >"$fake/head"
run
expect "second release succeeds" [ "$rc" -eq 0 ]
expect "state records B with A as previous" state_is "$B" "$A"
expect "release log has both releases" [ "$(grep -c ' release ' "$work/repo/deploy/release.log")" -eq 2 ]

: >"$fake/calls"
run rollback
expect "rollback succeeds" [ "$rc" -eq 0 ]
expect "rollback starts A" [ "$(cat "$fake/running")" = "$A" ]
expect "rollback builds nothing" sh -c "! grep -q ' build ' '$fake/calls'"
expect "rollback checks /api/version" grep -q "/api/version" "$fake/calls"
expect "after rollback latest is A" image_is leetkob-checker:latest "$A"
expect "state after rollback: A, previous B" state_is "$A" "$B"

run rollback
expect "a second rollback returns to B" state_is "$B" "$A"

echo "$C" >"$fake/head"
echo "$A" >"$fake/answer"
run
expect "a release whose /api/version shows another commit fails" [ "$rc" -ne 0 ]
expect "the failure names both commits" grep -q "reports '$A' instead of $C" "$fake/out"
expect "a failed release leaves the state alone" state_is "$B" "$A"
expect "a failed release leaves latest alone" image_is leetkob-api:latest "$B"
rm "$fake/answer"

touch "$fake/dirty"
: >"$fake/calls"
run
expect "uncommitted changes are refused" [ "$rc" -ne 0 ]
expect "nothing is built with uncommitted changes" [ ! -s "$fake/calls" ]
rm "$fake/dirty"

rm "$work/repo/deploy/release.state"
run rollback
expect "rollback without a recorded previous release is refused" [ "$rc" -ne 0 ]

run nonsense
expect "an unknown argument is refused" [ "$rc" -ne 0 ]

if [ "$status" -eq 0 ]; then
  echo "PASS: release tags by commit, checks /api/version and rolls back to the previous tag"
fi
exit "$status"
