#!/bin/sh
# Release and rollback of the stack in deploy/docker-compose.yml. Run on the VM from the clone.
#
#   sh deploy/release.sh            build the checked-out commit, tag the images with it, start
#                                   it and check that /api/version reports that commit
#   sh deploy/release.sh rollback   start the images of the previous release again (no build)
#                                   and check /api/version
#
# Set RELEASE_URL (for example https://tkob-leetkob.duckdns.org) to check through the public
# address with curl; without it the check asks nginx inside the `web` container.
#
# The current and previous release tags are kept in deploy/release.state (not in Git), and every
# run appends a line to deploy/release.log. After a successful run the images also carry the tag
# `latest`, so a plain `docker compose up -d` keeps the same release.
# Database migrations are not undone by a rollback: Flyway ignores migrations newer than the code
# (default `*:future`), so an older API starts on a newer schema, but it must not need a dropped
# column. See README.md, "Deployment runbook".
set -eu

root=$(cd "$(dirname "$0")/.." && pwd)
cd "$root"
compose="docker compose -f deploy/docker-compose.yml"
state=${RELEASE_STATE:-deploy/release.state}
history=${RELEASE_LOG:-deploy/release.log}
wait_seconds=${RELEASE_WAIT_SECONDS:-180}
# Images built from this repository and tagged per release (deploy/docker-compose.yml).
images="leetkob-api leetkob-judge-worker leetkob-sandbox-proxy leetkob-checker leetkob-web"
# Tag given to the images that ran before the first release made by this script.
first_tag=pre-release

now() { date -u +%Y-%m-%dT%H:%M:%SZ; }
fail() {
  echo "release: $*" >&2
  exit 1
}

read_state() { # key -> value, empty when unknown
  [ -f "$state" ] || return 0
  sed -n "s/^$1=//p" "$state" | head -n 1
}

write_state() { # current previous
  printf 'current=%s\nprevious=%s\n' "$1" "$2" >"$state.tmp"
  mv "$state.tmp" "$state"
}

tag_images() { # from-tag to-tag
  for image in $images; do
    docker image tag "$image:$1" "$image:$2"
  done
}

running_commit() { # prints the commit /api/version reports, empty when it cannot be read
  if [ -n "${RELEASE_URL:-}" ]; then
    body=$(curl -fsS --max-time 10 "$RELEASE_URL/api/version" 2>/dev/null) || body=
  else
    body=$($compose exec -T web wget -qO- http://127.0.0.1/api/version 2>/dev/null) || body=
  fi
  printf '%s' "$body" | sed -n 's/.*"commit" *: *"\([^"]*\)".*/\1/p'
}

wait_for_commit() { # expected commit; fails after wait_seconds
  waited=0
  while :; do
    got=$(running_commit)
    if [ "$got" = "$1" ]; then
      echo "release: /api/version reports $got"
      return 0
    fi
    if [ "$waited" -ge "$wait_seconds" ]; then
      fail "/api/version reports '${got:-nothing}' instead of $1 after ${wait_seconds}s"
    fi
    sleep 3
    waited=$((waited + 3))
  done
}

start() { # tag; starts the stack on the images with that tag
  LEETKOB_TAG=$1 $compose up -d --no-build
}

release() {
  git diff --quiet HEAD -- || fail "uncommitted changes; the version would not match a commit"
  sha=$(git rev-parse HEAD)
  current=$(read_state current)
  if [ -z "$current" ] && docker image inspect leetkob-api:latest >/dev/null 2>&1; then
    # First release made by this script: keep what runs now as the rollback target.
    tag_images latest "$first_tag"
    current=$first_tag
  fi
  echo "release: building $sha (previous release: ${current:-none})"
  LEETKOB_TAG=$sha GIT_SHA=$sha BUILT_AT=$(now) $compose --profile build build
  start "$sha"
  wait_for_commit "$sha"
  tag_images "$sha" latest
  if [ "$current" = "$sha" ]; then
    previous=$(read_state previous)
  else
    previous=$current
  fi
  write_state "$sha" "$previous"
  echo "$(now) release $sha previous=${previous:-none}" >>"$history"
  echo "release: running $sha; \`sh deploy/release.sh rollback\` goes back to ${previous:-nothing}"
}

rollback() {
  current=$(read_state current)
  previous=$(read_state previous)
  [ -n "$previous" ] || fail "no previous release recorded in $state"
  for image in $images; do
    docker image inspect "$image:$previous" >/dev/null 2>&1 ||
      fail "image $image:$previous is missing; cannot roll back"
  done
  echo "release: rolling back from ${current:-unknown} to $previous"
  start "$previous"
  if [ "$previous" = "$first_tag" ]; then
    # Images from before this script carry no commit; wait for the site to answer instead.
    echo "release: $first_tag has no version to check; waiting for the site to answer"
    waited=0
    until $compose exec -T web wget -qO /dev/null http://127.0.0.1/ 2>/dev/null; do
      [ "$waited" -lt "$wait_seconds" ] || fail "web does not answer after ${wait_seconds}s"
      sleep 3
      waited=$((waited + 3))
    done
  else
    wait_for_commit "$previous"
  fi
  tag_images "$previous" latest
  write_state "$previous" "$current"
  echo "$(now) rollback $previous previous=${current:-none}" >>"$history"
  echo "release: running $previous; \`sh deploy/release.sh rollback\` goes back to ${current:-nothing}"
}

case "${1:-release}" in
  release) release ;;
  rollback) rollback ;;
  *) fail "usage: sh deploy/release.sh [rollback]" ;;
esac
