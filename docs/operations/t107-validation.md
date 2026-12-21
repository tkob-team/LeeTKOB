# T107 local validation

Date: 2026-12-21, Asia/Ho_Chi_Minh (UTC+07:00).
Environment: macOS, JDK 25.0.5.1, Node 26.15.1, Python 3.12.16,
Docker Desktop 29.10.2; PostgreSQL Testcontainers and fake account data only.

With JDK 25 selected, the four root commands ran sequentially:

```sh
make lint
make format-check
make typecheck
make test
```

The successful run finished around 19:56 UTC+07:00. All three services passed
lint, formatting and type checks. Backend: 247 tests, zero failures/errors,
26 existing opt-in skips. Checker: 333 passed. Frontend: 502 passed in 77 files.
No existing tests were modified or disabled. CI's sandbox check remains separate.

After merging the updated T106 branch, which includes main's T159 version/footer
change, all four root gates passed again at approximately 19:58 UTC+07:00.
Integrated backend: 249 tests, zero failures/errors and 26 opt-in skips; checker:
333 passed; frontend: 514 passed in 78 files. The additional version/footer tests
come from the teammate's merged T159 change.

Following the independent review refinements, all four gates passed again at
approximately 20:12:25 UTC+07:00: backend 250 tests, zero failures/errors and
26 existing opt-in skips; checker 333 passed; frontend 519 passed in 80 files.
See [the independent review record](t106-t107-independent-review.md) for the
findings, fixes, regressions and re-review boundary.

Five new backend tests cover score/metadata visibility, zero and fractional
scores, range/precision/reason validation, publication, role/class/ownership
guards, immutable history and a later accepted appeal preserving an explicit
correction. The seven T106 appeal tests continue to pass. Three new UI tests
cover save/confirmation/history, failure and precision checks, and student reason
display. No real model call or deployment credential was needed.

The work is [PR #127](https://github.com/tkob-team/LeeTKOB/pull/127), following
[T106 #126](https://github.com/tkob-team/LeeTKOB/pull/126). Hosted CI, independent
review, merge and deployed walkthrough remain pending for T107; the tracker is unchanged.
