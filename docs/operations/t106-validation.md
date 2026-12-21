# T106 local validation

Date: 2026-12-21, Asia/Ho_Chi_Minh (UTC+07:00).
Host: macOS, JDK 25.0.5.1, Node 26.15.1, Python 3.12.16, Docker Desktop 29.10.2.
No real credentials, deployment database or model endpoint was used.

## Commands and observed results

From the repository root, with JDK 25 selected:

```sh
export JAVA_HOME=/Library/Java/JavaVirtualMachines/openjdk-25.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
make lint
make format-check
make typecheck
make test
```

The sequential root run completed successfully at approximately 19:44 UTC+07:00.
Lint, formatting and type checks passed in all three services.
Backend: 242 tests, zero failures/errors, 26 skips (the existing opt-in sandbox
and restart tests). Checker: 333 passed. Frontend: 499 passed across 76 files.
No existing test was changed or disabled. CI's separate sandbox job is still required.

New coverage consists of seven `AppealContractTest` methods, including simultaneous
creation and resolution (one success and one 409 for each), and four interaction
tests in `StudentAppeals.test.tsx` and `TaAppealsPage.test.tsx`.

V8 was left available for tracker T135. After naming the new migration V9,
the generated Maven target was cleaned and the root backend test entry point
was run again to check the final migration from an empty PostgreSQL database:

```sh
(cd backend && sh ./mvnw -B -ntp clean)
make test SERVICES=backend
```

The clean V9 backend run finished at 19:45:24 UTC+07:00: 242 tests,
zero failures/errors and the same 26 pre-existing opt-in skips.

## Independent review follow-up

After integrating main's T159 change and the independent review refinements,
all four root gates passed again at approximately 20:12:25 UTC+07:00.
Backend: 245 tests, zero failures/errors, 26 existing opt-in skips; checker:
333 passed; frontend: 515 passed in 78 files. The additional regressions cover
stale/overlapping refreshes, navigation/unmount and atomic deadline admission.
The cutoff reproduction returned 201 before the fix and 409 afterward, with
no event created. Four lifecycle regressions also failed before their fixes.

## Remaining acceptance evidence

Hosted CI, independent PR review, merge and a deployed two-student walkthrough
are separate checks. A local pass does not establish those results. The tracker
must not be marked Done until its main-merge/green-CI/link requirement is met.
Deployed account credentials must be supplied privately to the operator; this
change never reads a real `.env` or deploys over the running environment.
