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

## Not covered in run 1

- The rollback went to `pre-release`, images built before this script, so run 1 shows that the
  stack starts again on the previous images, not a rollback between two releases that both report
  a commit. Run 2 below covers that case.
- Run 1 had no new migration. Run 2 adds `V9__deduction_appeals.sql`.

# Run 2: rollback between two releases with a commit, across a migration

Status: **run on 2026-12-21, 22:21–22:56 +07**, same wrapper, same operator (Lê Tấn Hiệp (A)). Full
log on the VM in `~/rollback-check-2-2026-12-21.log`. The new release is `main` after PR #126
(T106 appeals, migration `V9__deduction_appeals.sql`); the previous one is `ac28c64` from run 1.

| | |
| --- | --- |
| Release running before step 1 | `ac28c64a735c360d12c97df988f2708532bc633a` |
| Commit expected after step 1 (`main` after PR #126) | `149c52958bd9361046142bca77a4b51212b672d7` |
| Final release (`main` after PR #129, T107, migration V10) | `e9edc67c29e7e7a7d08802098ae957bd83a88490` |

## 0. Before, with a database backup

```text
=== 2026-12-21 22:21:00 +0700 $ git status --short; git log --oneline -1; cat deploy/release.state
current=ac28c64a735c360d12c97df988f2708532bc633a
previous=pre-release
=== exit 0 at 22:21:00 +0700
=== 2026-12-21 22:21:04 +0700 $ curl -s https://tkob-leetkob.duckdns.org/api/version; echo
{"commit":"ac28c64a735c360d12c97df988f2708532bc633a","builtAt":"2026-12-21T13:02:08Z"}
=== exit 0 at 22:21:04 +0700
=== 2026-12-21 22:21:09 +0700 $ docker compose -f deploy/docker-compose.yml exec -T postgres sh -c 'pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB"' | gzip > ~/backup-before-t106-$(date +%F-%H%M).sql.gz && ls -lh ~/backup-before-t106-*
-rw-rw-r-- 1 ubuntu ubuntu 685K Dec 21 15:21 /home/ubuntu/backup-before-t106-2026-12-21-1521.sql.gz
=== exit 0 at 22:21:10 +0700
```

The backup (685 KB, file time in UTC) stays on the VM and is not committed: it holds account data.
It was not needed.

## 1. Deploy the release with migration V9

```text
=== 2026-12-21 22:21:15 +0700 $ git pull --ff-only && git rev-parse HEAD
=== exit 0 at 22:21:17 +0700
=== 2026-12-21 22:21:19 +0700 $ RELEASE_URL=https://tkob-leetkob.duckdns.org sh deploy/release.sh
release: building 149c52958bd9361046142bca77a4b51212b672d7 (previous release: ac28c64a735c360d12c97df988f2708532bc633a)
release: /api/version reports 149c52958bd9361046142bca77a4b51212b672d7
release: running 149c52958bd9361046142bca77a4b51212b672d7; `sh deploy/release.sh rollback` goes back to ac28c64a735c360d12c97df988f2708532bc633a
=== exit 0 at 22:22:53 +0700
=== 2026-12-21 22:23:18 +0700 $ cat deploy/release.state; curl -s https://tkob-leetkob.duckdns.org/api/version; echo
current=149c52958bd9361046142bca77a4b51212b672d7
previous=ac28c64a735c360d12c97df988f2708532bc633a
{"commit":"149c52958bd9361046142bca77a4b51212b672d7","builtAt":"2026-12-21T15:21:19Z"}
=== exit 0 at 22:23:18 +0700
=== 2026-12-21 22:23:25 +0700 $ docker compose -f deploy/docker-compose.yml exec -T postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "select version, success from flyway_schema_history order by installed_rank desc limit 3"'
9|t
7|t
6|t
=== exit 0 at 22:23:25 +0700
```

Flyway applied V9. Footer `Phiên bản 149c529`
([t159-4-footer-release-149c529.png](t159-4-footer-release-149c529.png), clock 22:26, before the
rollback).

## 2. Roll back to `ac28c64`, which runs on the newer schema

```text
=== 2026-12-21 22:26:19 +0700 $ RELEASE_URL=https://tkob-leetkob.duckdns.org sh deploy/release.sh rollback
release: rolling back from 149c52958bd9361046142bca77a4b51212b672d7 to ac28c64a735c360d12c97df988f2708532bc633a
release: /api/version reports ac28c64a735c360d12c97df988f2708532bc633a
release: running ac28c64a735c360d12c97df988f2708532bc633a; `sh deploy/release.sh rollback` goes back to 149c52958bd9361046142bca77a4b51212b672d7
=== exit 0 at 22:26:58 +0700
=== 2026-12-21 22:27:11 +0700 $ cat deploy/release.state; curl -s https://tkob-leetkob.duckdns.org/api/version; echo
current=ac28c64a735c360d12c97df988f2708532bc633a
previous=149c52958bd9361046142bca77a4b51212b672d7
{"commit":"ac28c64a735c360d12c97df988f2708532bc633a","builtAt":"2026-12-21T13:02:08Z"}
=== exit 0 at 22:27:11 +0700
=== 2026-12-21 22:27:14 +0700 $ docker compose -f deploy/docker-compose.yml logs --since 5m api | grep -iE 'flyway|migration|ERROR' | tail -n 15
"message":"Successfully validated 8 migrations (execution time 00:00.226s)"
"message":"Current version of schema \"public\": 9"
"message":"outOfOrder mode is active. Migration of schema \"public\" may not be reproducible."
"message":"Schema \"public\" is up to date. No migration necessary."
=== exit 0 at 22:27:15 +0700
```

(The four log lines are shortened to their `message` field; the full JSON lines are in the VM log.)

The rollback took 39 s and rebuilt nothing: `builtAt` is the 13:02:08Z of run 1, so the old images
were reused. Release `ac28c64` knows 8 migrations, finds schema version 9, starts without error and
does not touch the database: V9 only adds new objects (two tables, a trigger function, two triggers) and changes no existing table, so the older code keeps working. Rolling back the
code does not roll back the schema; the appeal tables stay, unused, until the next release. Footer
`Phiên bản ac28c64` ([t159-5-footer-rollback-ac28c64.png](t159-5-footer-rollback-ac28c64.png),
clock 22:27).

## 3. Deploy again

```text
=== 2026-12-21 22:27:33 +0700 $ RELEASE_URL=https://tkob-leetkob.duckdns.org sh deploy/release.sh
release: building 149c52958bd9361046142bca77a4b51212b672d7 (previous release: ac28c64a735c360d12c97df988f2708532bc633a)
release: /api/version reports 149c52958bd9361046142bca77a4b51212b672d7
release: running 149c52958bd9361046142bca77a4b51212b672d7; `sh deploy/release.sh rollback` goes back to ac28c64a735c360d12c97df988f2708532bc633a
=== exit 0 at 22:28:17 +0700
=== 2026-12-21 22:28:17 +0700 $ cat deploy/release.state; curl -s https://tkob-leetkob.duckdns.org/api/version; echo; tail -n 3 deploy/release.log
current=149c52958bd9361046142bca77a4b51212b672d7
previous=ac28c64a735c360d12c97df988f2708532bc633a
{"commit":"149c52958bd9361046142bca77a4b51212b672d7","builtAt":"2026-12-21T15:27:33Z"}
2026-12-21T15:22:53Z release 149c52958bd9361046142bca77a4b51212b672d7 previous=ac28c64a735c360d12c97df988f2708532bc633a
2026-12-21T15:26:58Z rollback ac28c64a735c360d12c97df988f2708532bc633a previous=149c52958bd9361046142bca77a4b51212b672d7
2026-12-21T15:28:17Z release 149c52958bd9361046142bca77a4b51212b672d7 previous=ac28c64a735c360d12c97df988f2708532bc633a
=== exit 0 at 22:28:17 +0700
```

Footer `Phiên bản 149c529` again
([t159-6-footer-redeploy-149c529.png](t159-6-footer-redeploy-149c529.png), clock 22:28).

## 4. Final release: T107 and migration V10

PR #127 (T107) had been merged into its stacked base branch `feat/hoang-t106-appeals` instead of
`main`, so release `149c529` did not contain it; the Flyway table above shows no V10. PR #129 carried
the same diff into `main`. Release of that commit:

```text
=== 2026-12-21 22:41:29 +0700 $ git pull --ff-only && git rev-parse HEAD
=== exit 0 at 22:41:30 +0700
=== 2026-12-21 22:41:34 +0700 $ RELEASE_URL=https://tkob-leetkob.duckdns.org sh deploy/release.sh
release: building e9edc67c29e7e7a7d08802098ae957bd83a88490 (previous release: 149c52958bd9361046142bca77a4b51212b672d7)
release: /api/version reports e9edc67c29e7e7a7d08802098ae957bd83a88490
release: running e9edc67c29e7e7a7d08802098ae957bd83a88490; `sh deploy/release.sh rollback` goes back to 149c52958bd9361046142bca77a4b51212b672d7
=== exit 0 at 22:43:02 +0700
=== 2026-12-21 22:44:29 +0700 $ cat deploy/release.state; curl -s https://tkob-leetkob.duckdns.org/api/version; echo
current=e9edc67c29e7e7a7d08802098ae957bd83a88490
previous=149c52958bd9361046142bca77a4b51212b672d7
{"commit":"e9edc67c29e7e7a7d08802098ae957bd83a88490","builtAt":"2026-12-21T15:41:34Z"}
=== exit 0 at 22:44:29 +0700
=== 2026-12-21 22:44:34 +0700 $ docker compose -f deploy/docker-compose.yml exec -T postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "select version, success from flyway_schema_history order by installed_rank desc limit 2"'
10|t
9|t
=== exit 0 at 22:44:34 +0700
```

Flyway applied V10. Footer `Phiên bản e9edc67`
([t159-7-footer-release-e9edc67.png](t159-7-footer-release-e9edc67.png), clock 22:44).

## 5. Roll back across V10, then deploy the final release again

```text
=== 2026-12-21 22:53:29 +0700 $ RELEASE_URL=https://tkob-leetkob.duckdns.org sh deploy/release.sh rollback
release: rolling back from e9edc67c29e7e7a7d08802098ae957bd83a88490 to 149c52958bd9361046142bca77a4b51212b672d7
release: /api/version reports 149c52958bd9361046142bca77a4b51212b672d7
release: running 149c52958bd9361046142bca77a4b51212b672d7; `sh deploy/release.sh rollback` goes back to e9edc67c29e7e7a7d08802098ae957bd83a88490
=== exit 0 at 22:54:08 +0700
=== 2026-12-21 22:54:31 +0700 $ cat deploy/release.state; curl -s https://tkob-leetkob.duckdns.org/api/version; echo
current=149c52958bd9361046142bca77a4b51212b672d7
previous=e9edc67c29e7e7a7d08802098ae957bd83a88490
{"commit":"149c52958bd9361046142bca77a4b51212b672d7","builtAt":"2026-12-21T15:27:33Z"}
=== exit 0 at 22:54:31 +0700
=== 2026-12-21 22:54:35 +0700 $ docker compose -f deploy/docker-compose.yml logs --since 3m api | grep -iE 'flyway|migration|ERROR' | tail -n 15
"message":"Successfully validated 9 migrations (execution time 00:00.148s)"
"message":"Current version of schema \"public\": 10"
"message":"outOfOrder mode is active. Migration of schema \"public\" may not be reproducible."
"message":"Schema \"public\" has a version (10) that is newer than the latest available migration (9) !"
"message":"Schema \"public\" is up to date. No migration necessary."
=== exit 0 at 22:54:35 +0700
=== 2026-12-21 22:54:52 +0700 $ RELEASE_URL=https://tkob-leetkob.duckdns.org sh deploy/release.sh
release: building e9edc67c29e7e7a7d08802098ae957bd83a88490 (previous release: 149c52958bd9361046142bca77a4b51212b672d7)
release: /api/version reports e9edc67c29e7e7a7d08802098ae957bd83a88490
release: running e9edc67c29e7e7a7d08802098ae957bd83a88490; `sh deploy/release.sh rollback` goes back to 149c52958bd9361046142bca77a4b51212b672d7
=== exit 0 at 22:55:36 +0700
=== 2026-12-21 22:56:14 +0700 $ cat deploy/release.state; curl -s https://tkob-leetkob.duckdns.org/api/version; echo; tail -n 3 deploy/release.log
current=e9edc67c29e7e7a7d08802098ae957bd83a88490
previous=149c52958bd9361046142bca77a4b51212b672d7
{"commit":"e9edc67c29e7e7a7d08802098ae957bd83a88490","builtAt":"2026-12-21T15:54:53Z"}
2026-12-21T15:43:02Z release e9edc67c29e7e7a7d08802098ae957bd83a88490 previous=149c52958bd9361046142bca77a4b51212b672d7
2026-12-21T15:54:08Z rollback 149c52958bd9361046142bca77a4b51212b672d7 previous=e9edc67c29e7e7a7d08802098ae957bd83a88490
2026-12-21T15:55:36Z release e9edc67c29e7e7a7d08802098ae957bd83a88490 previous=149c52958bd9361046142bca77a4b51212b672d7
=== exit 0 at 22:56:14 +0700
```

(Log lines shortened to their `message` field, as in step 2.)

The rollback took 39 s with no build (`builtAt` 15:27:33Z is the image of step 3). Release `149c529`
knows 9 migrations, finds schema version 10 and starts: Flyway logs a warning that the schema is newer
than its migrations, then "up to date", and changes nothing. V10 only adds new objects (table
`grade_adjustments`, an index, a trigger), so the older code keeps working; the table stays until the
next release. Footer `Phiên bản 149c529`
([t159-8-footer-rollback-149c529.png](t159-8-footer-rollback-149c529.png), clock 22:54).
Deploying again took 44 s and the site is back on the final release `e9edc67`
([t159-9-footer-redeploy-e9edc67.png](t159-9-footer-redeploy-e9edc67.png), clock 22:56).
`release.log` has the lines release, rollback, release for this pair.

## Not covered in run 2

- Migrations are never rolled back; a code rollback only works while every migration since the
  previous release is additive, as V9 and V10 are. A migration that renamed or dropped a column
  would need the expand/contract steps of IA#2 before a code rollback is safe; none so far does.
