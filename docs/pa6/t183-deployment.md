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

## Before release 2: can it go back to `12a4507`?

Yes. Checked on 2027-01-02, 17:52 +07, on one machine, not on the VM, with a new PostgreSQL 17:

1. `12a4507` created the schema (V12). The code of release 2 (`5eb9d28`, the branch of #176) then
   migrated it to V13 and V15. There is no V14: #175 is not merged. That code also edited a
   constraint and created an account with a temporary password.
2. With 0 open `check_jobs` and `judge_jobs`, the API, the judge worker with its sandbox and the
   checker worker of `12a4507` were started on that database.

| Step with `12a4507` on schema V15 | Result |
| --- | --- |
| Start of the API | Flyway: the schema is newer, `No migration necessary` |
| Sign in as administrator, TA and two students | 200 |
| TA creates a lab with two tests and two constraints | 201 |
| A solution with `std::sort` | `AC`; `violation` by the hard rule, `unsure` for the model constraint (`MODEL_OFF=1`) |
| A solution that does not sort | `WA` |
| Review queue | 200, shows both findings |
| Open jobs afterwards, errors in the three logs | 0, 0 |

The API was called by a script, not through the pages, and no model was called.

To go back on the VM: wait until both counts are 0, then `sh deploy/release.sh rollback`. The database
stays as it is.

```sql
select count(*) from check_jobs where finished_at is null;
select count(*) from judge_jobs where finished_at is null;
```

The count of `check_jobs` matters because an edit of a constraint opens jobs again. Release 2 checks
only the edited constraint; the worker of `12a4507` would send all of them to the model again.

After a rollback a temporary password works without being changed, and constraints cannot be edited.
Edits that were made stay in force.

## Still to do

- The main flow through the UI on this version: T110 (steps in
  [t110-deployed-flow.md](t110-deployed-flow.md)).
- UptimeRobot: the keyword monitor still expects `67103f2` and reports Down until it is changed or
  deleted.
- Release 2, when the last changes for the demo are merged.
