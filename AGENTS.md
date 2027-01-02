# AGENTS.md

Rules for AI coding agents (Claude Code, Codex) working in this repository. This file is the single source; `CLAUDE.md` only imports it.

## Stack

- `backend/`: Java 25, Spring Boot 4.1 (modular monolith), Maven wrapper, PostgreSQL with Flyway migrations, JWT resource server (HS256). Tests use Testcontainers (Docker required).
- `checker/`: Python 3.12 only, managed with uv. Source in `src/checker/`, tests in `tests/`.
- `frontend/`: React, Vite, TypeScript on Node.js 22 (`frontend/.nvmrc`); install once with `cd frontend && npm ci`.
- Database: PostgreSQL only. No RAG, vector database, or model training.
- Run everything from a shell with JDK 25 selected (on Windows, inside WSL).

## Commands

Run from the repository root. Each command runs backend, checker and frontend and never modifies files.

```sh
make lint
make format-check
make typecheck
make test
```

- Fix formatting by hand: `cd backend && sh ./mvnw spotless:apply`, `cd checker && uv run --locked ruff format .`.
- Run all four before opening a PR. CI runs the same commands.

## Conventions

- Backend format: google-java-format via Spotless, Checkstyle fails on warnings. Checker: ruff (line length 100), mypy strict.
- Every change goes through a pull request. Fill in the PR template, including the AI-LOG question.
- Behaviour covered by `docs/contract/` must change together with the contract document and its tests.
- Add an entry to `AI-LOG.md` for AI-assisted work: tool, task, Kept, Changed, Rejected.
- Repository documentation is in English.
- UI follows docs/design-system/; feature code lives in frontend/src/features/<flow>/ and never hard-codes colours, sizes or radii.
- Configuration comes from environment variables listed in `.env.example` (names only, no values).
- Verify the exact `make` entry points in the documented shell before claiming success: manual Git Bash commands passed while the WSL make run failed on missing uv/JDK 17 ([T01 incident record, b76ccd5](https://github.com/tkob-team/LeeTKOB/blob/b76ccd5/AI-LOG.md)).
- In the sandbox run phase, exit 137 is a student verdict (MEMORY) only when Docker reports OOMKilled; otherwise it is an infrastructure failure and is retried: submissions over the memory limit were reported as infrastructure errors ([PR #117](https://github.com/tkob-team/LeeTKOB/pull/117)).
- Frontend code must not rely on secure-context-only APIs such as `crypto.randomUUID`: the deployment may run over plain HTTP ([PR #39](https://github.com/tkob-team/LeeTKOB/pull/39)).
- Behind a proxy, per-IP limits take the client address from `X-Forwarded-For` set by a trusted proxy only ([PR #33](https://github.com/tkob-team/LeeTKOB/pull/33), [#42](https://github.com/tkob-team/LeeTKOB/pull/42)).
- One commit is one complete part that one sentence can describe, together with its tests; commit the tests before or with the code, and commit as soon as the part works (PA#3 C7 and PA#4 C3 lost points: commits were split after the work was done, and three guardrails shared commit a33860b).
- A change to configuration outside the repository (ruleset, required checks, secrets, host configuration) adds its exported JSON or a screenshot to `docs/` in the same pull request; for secrets, names only (PA#4 C1: `eval` was a required check, but nothing in the repository showed it).
- A manual check (a walkthrough on the deployment, a load test, an alert) is recorded in a file under `docs/`: the time with its time zone, the commands, and the results.
- An endpoint that a user flow needs has a UI that calls it and a whole-flow test through that UI; a script that calls the API does not replace walking the flow in the UI (PA#4 called `POST /labs/{labId}/review-sample` from a script, so the TA page that never called it was only found in the walkthrough of 2026-12-22, [PR #141](https://github.com/tkob-team/LeeTKOB/pull/141)).
- Never edit a migration that has already been applied. Append a new Flyway migration. Keep its schema compatible with the previously deployed application: add objects first, and make new columns nullable or supply a compatible default. For a rename or removal, expand in one release (add the replacement, write both where applicable, backfill and verify, then switch reads and writes); contract in a later release only after the previous rollback target no longer reads or writes the old object. Record the compatibility check and the point of no return before contracting. Code rollback does not roll back the database ([T159 run 2](docs/pa5/rollback-check.md#not-covered-in-run-2)).
- A test that reads a file outside its service folder declares that path in the service's inputs in `.github/ci-services.json`, or the sparse checkout of its pull request fails ([ADR 0004](docs/decisions/0004-affected-services.md)).

## Never

- Never put a secret (API key, JWT secret, password) in code, tests, logs, commits, or the sandbox that runs student code; real values live only in an untracked `.env`.
- Never call a real model from a unit test; use fakes or recorded responses.
- Never edit an existing test, expected output, eval dataset, or label to make a check pass. Fix the code. Adding new tests is fine. CI enforces this: an edit of an existing test or of `eval/` stays red until another team member approves it ([ADR 0005](docs/decisions/0005-test-edit-guard.md)).
- Never skip, disable, or weaken a check (lint, format, typecheck, test, secrets) or the `main` ruleset.
- Never push directly to `main`, force-push, or create release tags (`pa*`) unless the user asks.
- Never squash, split, or rewrite commits after the work is done (PA#3 C7).
- Never stage with `git add -A` or `git add .`; add each file by name (`git add -A` pulled screenshots into the commit of [PR #93](https://github.com/tkob-team/LeeTKOB/pull/93)).

## Permissions

Three policy levels apply to every agent; keep them in sync with `.claude/settings.json` and `.codex/`.
What is runtime-enforced and what remains an instruction: see `docs/pa2/agent-permissions.md`.

**Allowed (no prompt)**
- Read files in the repository.
- Run the four `make` commands and `git status`, `git diff`, `git log`.
- Edit source, tests (adding or extending), and docs inside the repository.

**Ask first**
- Add or change dependencies (`pom.xml`, `pyproject.toml`, lockfiles).
- Edit `Makefile`, `.github/`, or database migrations.
- `git commit`, `git push`, creating or merging a pull request, Docker commands.
- Any command that needs network access or writes outside the repository.
- `git checkout --` or `git restore` on a file with uncommitted changes: it reverted the agent's own nginx.conf edits ([PR #42](https://github.com/tkob-team/LeeTKOB/pull/42)).

**Never (policy; matching shell commands are blocked)**
- Read or edit `.env` or any file holding real secrets.
- Force-push, push to `main`, delete branches or tags.
- Edit eval data or labels; destructive commands such as `rm -rf`.
