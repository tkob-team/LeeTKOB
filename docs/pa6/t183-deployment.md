# T183: deployment of the PA#6 version

## Release 1: `12a4507`, 2027-01-02

Run by Hoang's assistant over SSH after Hoang's approval, 13:46–13:49 +07. CI of
[`12a4507`](https://github.com/tkob-team/LeeTKOB/commit/12a4507176198176cc3bea6158497f7a43f17bfc)
on `main` was green. It brings migrations V11 (T135) and V12 (T152) and the fix of the hard-rule hang
(T191).

| Time (+07) | Step | Result |
| --- | --- | --- |
| 13:46:37 | `git pull --ff-only` | `12a4507` |
| 13:46:39 | `pg_dump`, gzip | `~/backup-before-pa6-2027-01-02-0646.sql.gz`, 1,236,064 bytes; `gzip -t` passed and the dump ends with "dump complete". Stays on the VM: it holds account data |
| 13:46:41 | Open jobs | `check_jobs` 0, `judge_jobs` 0 |
| 13:46:41 | `RELEASE_URL=https://tkob-leetkob.duckdns.org sh deploy/release.sh` | exit 0, `/api/version reports 12a4507…` |
| 13:48:22 | Flyway | V11 and V12, success |
| 13:48:37 | Open jobs | `check_jobs` 0 |
| 13:48:53 | From outside | `/api/version` is `12a4507…`; `/` 200; `/api/classes` without a token 401 |

Every service runs the new images with 0 restarts. The API and both workers logged no error. `web`
logged nine refused connections between 13:48:07 and 13:48:33, all from the version check of
`release.sh` while the API was starting: about 30 seconds without the API.

`sh deploy/release.sh rollback` goes back to `67103f2` (`pa5`).

## Still to do

- The main flow through the UI on this version: T110 (steps in
  [t110-deployed-flow.md](t110-deployed-flow.md)).
- UptimeRobot: the keyword monitor still expects `67103f2` and reports Down until it is changed or
  deleted.
- Release 2, when the last changes for the demo are merged.
