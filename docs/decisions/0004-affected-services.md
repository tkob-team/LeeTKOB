# ADR 0004: Check only the affected services in a pull request

Status: accepted (2026-12-17, T158).

Every pull request ran lint, format, type and test checks of the backend, the checker and
the frontend, one after the other, even when it changed only one of them or only
documentation. Pull requests now run the checks of the services they affect, and the
tests of different services run in parallel.

## Decision

`.github/ci-services.json` is the only place that declares which paths each service reads
(its inputs). `scripts/ci-affected.sh` compares them with the pull request's own changes
(`BASE...HEAD`, without rename detection, so a moved file also counts for the service it
left). One file can affect several services.

- `docs/` and Markdown files in the repository root affect no service, except
  `docs/contract/` (affects all) and `docs/design-system/` (an input of the frontend).
- A file that matches no entry, such as `Makefile`, `.github/`, `scripts/` or a new folder,
  runs everything. So do a failed or empty diff and every event other than `pull_request`:
  pushes to `main`, tags `pa*` and manual runs always check everything.
- The required checks keep their names and always report. `lint`, `format-check` and
  `typecheck` call `make` with `SERVICES`. `test` summarises one parallel leg per service.
  `sandbox` skips its steps when neither `sandbox/` nor `backend/` is affected.
- A missing list is never a pass: these checks fail when the `affected` job does not
  succeed, `make` refuses an empty or unknown `SERVICES`, and `test` accepts skipped legs
  only when the list says `none`.
- Each test leg checks out only the declared inputs plus `Makefile`, `.github/` and
  `scripts/`. A test that reads an undeclared file fails in the pull request that adds it,
  instead of being skipped by a later one.

`eval` and `secrets` do not use the list. `eval` has its own rule
([ADR 0003](0003-eval-gate-cache.md)), and `secrets` always scans the full history.

A `paths:` filter on the trigger was rejected: a required check that never starts blocks
the pull request.

## Adding a service

1. Add it to `services` in `.github/ci-services.json` with every path its tests read.
2. Add it to `ALL_SERVICES` and to `run_all` and its targets in the `Makefile`. The script
   test fails when the two lists differ.
3. Install its toolchain in `.github/actions/setup-checks/action.yml`, and adjust the
   Docker step of `test-service` if its tests need no containers.
4. Add its cases to `scripts/test-ci-affected.sh`.

## Limits

- The sparse checkout protects only the tests. `lint`, `format-check`, `typecheck` and
  `sandbox` use a full checkout, so an undeclared input there goes unnoticed.
- A test that silently skips when a file is missing would hide an undeclared input.
- `Makefile`, `.github/` and `scripts/` are visible to every leg. Reading them is safe,
  because a change to them runs everything.
- Services also depend on each other at run time, through the HTTP API and the database.
  Those agreements belong in `docs/contract/`, which runs everything when it changes.
- The full run on `main` is the safety net for all of these, but it reports after the merge.
