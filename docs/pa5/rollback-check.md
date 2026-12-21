# Release and rollback check on the VM (T159)

Manual check of `deploy/release.sh` on the deployment
(README.md, "Deployment runbook", step 5). Run on the VM from the clone of step 2 of the runbook (`~/leetkob`), as the
user `ubuntu`. Times are in Asia/Ho_Chi_Minh (+07).

Status: **run on 2026-12-21, 19:56–20:05 +07.** Every command ran through a small wrapper that logs
the time, the command, its output and its exit code. The full log stays on the VM in
`~/rollback-check-2026-12-21.log`; the excerpts below keep the time lines, the `release:` lines, the
versions and the release state, and leave out the Docker build output.

| | |
| --- | --- |
| Operator | Lê Tấn Hiệp (A) |
| Site | https://tkob-leetkob.duckdns.org |
| Commit expected after step 1 (`main` after PR #125) | `ac28c64a735c360d12c97df988f2708532bc633a` |
| Release running before step 1 | none recorded (images built before `release.sh`, tagged `pre-release` by its first run) |

## 0. Before

- Time (+07): 2026-12-21 19:56:03
- Output:

```text
=== 2026-12-21 19:56:03 +0700 $ git status --short && git log --oneline -1
=== exit 0 at 19:56:03 +0700
=== 2026-12-21 19:56:03 +0700 $ cat deploy/release.state 2>/dev/null || echo 'no release.state yet'
=== exit 0 at 19:56:03 +0700
=== 2026-12-21 19:56:03 +0700 $ curl -s -o /dev/null -w '%{http_code}\n' https://tkob-leetkob.duckdns.org/api/version
401
=== exit 0 at 19:56:04 +0700
```

`git status --short` printed nothing (clean tree). `/api/version` answered `401`: the running images
predate the endpoint, as expected.

## 1. Deploy the new release

- Start (+07): 19:56:11  End (+07): 19:58:41
- Output:

```text
=== 2026-12-21 19:56:11 +0700 $ git pull --ff-only && git rev-parse HEAD
=== exit 0 at 19:56:12 +0700
=== 2026-12-21 19:56:16 +0700 $ RELEASE_URL=https://tkob-leetkob.duckdns.org sh deploy/release.sh
release: building ac28c64a735c360d12c97df988f2708532bc633a (previous release: pre-release)
release: /api/version reports ac28c64a735c360d12c97df988f2708532bc633a
release: running ac28c64a735c360d12c97df988f2708532bc633a; `sh deploy/release.sh rollback` goes back to pre-release
=== exit 0 at 19:58:41 +0700
=== 2026-12-21 19:58:56 +0700 $ cat deploy/release.state
current=ac28c64a735c360d12c97df988f2708532bc633a
previous=pre-release
=== exit 0 at 19:58:56 +0700
=== 2026-12-21 19:59:01 +0700 $ curl -s https://tkob-leetkob.duckdns.org/api/version; echo
{"commit":"ac28c64a735c360d12c97df988f2708532bc633a","builtAt":"2026-12-21T12:56:17Z"}
=== exit 0 at 19:59:01 +0700
=== 2026-12-21 19:59:27 +0700 $ docker image ls --format '{{.Repository}}:{{.Tag}}' | grep '^leetkob-api'
leetkob-api:ac28c64a735c360d12c97df988f2708532bc633a
leetkob-api:latest
leetkob-api:pre-release
=== exit 0 at 19:59:27 +0700
```

- Footer seen in the browser: `Phiên bản ac28c64` ([t159-1-footer-release.png](t159-1-footer-release.png)).
  The screenshot does not show the clock; it was taken after the `curl` of 19:59:01 above and before
  the rollback of 19:59:46.

## 2. Roll back

- Start (+07): 19:59:46  End (+07): 20:00:01
- Output:

```text
=== 2026-12-21 19:59:46 +0700 $ RELEASE_URL=https://tkob-leetkob.duckdns.org sh deploy/release.sh rollback
release: rolling back from ac28c64a735c360d12c97df988f2708532bc633a to pre-release
release: pre-release has no version to check; waiting for the site to answer
release: running pre-release; `sh deploy/release.sh rollback` goes back to ac28c64a735c360d12c97df988f2708532bc633a
=== exit 0 at 20:00:01 +0700
=== 2026-12-21 20:00:25 +0700 $ cat deploy/release.state
current=pre-release
previous=ac28c64a735c360d12c97df988f2708532bc633a
=== exit 0 at 20:00:25 +0700
=== 2026-12-21 20:00:31 +0700 $ curl -s -w '\n%{http_code}\n' https://tkob-leetkob.duckdns.org/api/version
401
=== exit 0 at 20:00:31 +0700
=== 2026-12-21 20:00:38 +0700 $ docker compose -f deploy/docker-compose.yml ps --format '{{.Service}} {{.Image}}'
api leetkob-api:pre-release
checker-worker leetkob-checker:pre-release
judge-worker leetkob-judge-worker:pre-release
sandbox-proxy leetkob-sandbox-proxy:pre-release
web leetkob-web:pre-release
=== exit 0 at 20:00:38 +0700
```

No build ran. Every service went back to the `pre-release` images, `/api/version` answers `401` and
the footer is gone while the login page still answers
([t159-2-footer-rollback.png](t159-2-footer-rollback.png), clock 20:00).

## 3. Deploy again

- Start (+07): 20:02:07  End (+07): 20:02:52
- Output:

```text
=== 2026-12-21 20:02:07 +0700 $ RELEASE_URL=https://tkob-leetkob.duckdns.org sh deploy/release.sh
release: building ac28c64a735c360d12c97df988f2708532bc633a (previous release: pre-release)
release: /api/version reports ac28c64a735c360d12c97df988f2708532bc633a
release: running ac28c64a735c360d12c97df988f2708532bc633a; `sh deploy/release.sh rollback` goes back to pre-release
=== exit 0 at 20:02:52 +0700
=== 2026-12-21 20:03:06 +0700 $ cat deploy/release.state
current=ac28c64a735c360d12c97df988f2708532bc633a
previous=pre-release
=== exit 0 at 20:03:06 +0700
=== 2026-12-21 20:03:10 +0700 $ curl -s https://tkob-leetkob.duckdns.org/api/version; echo
{"commit":"ac28c64a735c360d12c97df988f2708532bc633a","builtAt":"2026-12-21T13:02:08Z"}
=== exit 0 at 20:03:10 +0700
=== 2026-12-21 20:03:13 +0700 $ tail -n 3 deploy/release.log
2026-12-21T12:58:40Z release ac28c64a735c360d12c97df988f2708532bc633a previous=pre-release
2026-12-21T13:00:01Z rollback pre-release previous=ac28c64a735c360d12c97df988f2708532bc633a
2026-12-21T13:02:52Z release ac28c64a735c360d12c97df988f2708532bc633a previous=pre-release
=== exit 0 at 20:03:13 +0700
```

The build was cached (45 s instead of 2 min 25 s). `release.log` has the lines release, rollback,
release (times in UTC). Footer `Phiên bản ac28c64` again
([t159-3-footer-redeploy.png](t159-3-footer-redeploy.png), clock 20:03).

## 4. After

- Time (+07): 20:04–20:05
- Result: signed in as each seeded role on release `ac28c64`; each page shows `Phiên bản ac28c64`:
  student ([t159-student.png](t159-student.png), 20:04), TA ([t159-ta.png](t159-ta.png), 20:04),
  admin ([t159-admin.png](t159-admin.png), 20:05).

## Not covered

- The rollback went to `pre-release`, images built before this script, so it shows that the stack
  starts again on the previous images, not a rollback between two releases that both report a
  commit. That case is checked after the next release that adds a database migration.
- Rolling back does not undo migrations; this run had no new migration.
