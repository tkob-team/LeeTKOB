# PA#3 data boundaries - 1.4.0

Schema: `backend/src/main/resources/db/migration/V4__pa3_boundaries.sql`.
Test: `backend/src/test/java/com/leetkob/backend/Pa3BoundariesMigrationTest.java`.
Each table has one writer flow. Other flows read it and never write it.

| Table / columns | Writer | Readers |
| --- | --- | --- |
| `users.email`, `password_hash`, `display_name` | Accounts (registration, login) | All flows (display name only; never the hash) |
| `labs.title`, `statement_md`, `cpu_time_ms`, `memory_mb` | Lab authoring (TA) | Judge, checker, student UI |
| `labs.cost_cap_usd` (V11) | Lab authoring (TA) | Checker and its operations page, TA UI; never returned to students |
| `lab_tests` | Lab authoring (TA) | Judge only; never returned to students |
| `lab_constraints` (incl. `deduction`) | Lab authoring (TA) | Checker, grading, UI |
| `judge_jobs` | Judge (Hoà) | Submission status |
| `check_jobs` | Judge enqueues; checker claims and finishes | Submission status |
| `findings` | Checker; lab authoring only removes the ones an edit cancels (V15) | Grading, student and TA UI |
| `constraint_edits`, `cancelled_findings`, `cancelled_finding_reviews` (V15) | Lab authoring (TA) | TA and student UI (`constraint_edits` only) |
| `model_calls` | Checker (model adapter) | Cost and observability reports |

## Rules

1. Limits: CPU time 1000–5000 ms (default 1000), memory 64–512 MB (default 256).
   Wall time is 3 × CPU time (FAQ-05) and is computed, not stored.
   Model cost cap 0–10 USD, null by default: null means the formula of `docs/pa4/cost-cap.md`.
2. The judge (Hoà) inserts the `check_jobs` row in the same transaction that stores an
   AC result in `judge_jobs`. A non-AC result creates no check job. Claims use the same
   lease rules as `judge_jobs` (see `internal-judge.md`).
3. A finding is written once per (`submission_id`, `constraint_code`):
   `insert ... on conflict do nothing`. A finding is never updated or replaced; a retried
   check job that loses the race keeps the first row. An edit of the constraint moves the row to
   `cancelled_findings` and opens the check job again ([constraint edits](constraint-edits.md)); the
   worker then grades only the constraints without a finding.
4. The model never writes a deduction. `findings` has no deduction column; the
   deduction comes only from `lab_constraints.deduction`, written by a TA. Model output
   only sets `verdict`, `evidence` and `reason` through the checker.
5. `findings.evidence` is a JSON array of `{"line": <int>, "text": <string>}`.
   `unsure_cause` is null or one of `model`, `schema`, `timeout`, `evidence`, `cost_cap`.
   `findings.code_sha256` and `findings.constraint_text_sha256` (V7) are the SHA-256 hex of
   the original submitted code and of the constraint text at grading time.
   `findings.normalized_code_sha256` (V12) is the optional SHA-256 of the line-preserving,
   comment-free and spacing-normalized source. Reuse requires a match on the exact or normalized
   code hash, lab, constraint code and constraint text hash, with `source = 'model'`.
   The copied evidence uses the original text from the later submission at the same line numbers.
   Findings with a null normalized hash can still match through the original hash. See
   [verdict reuse](../pa4/cost-cap.md#verdict-reuse).
6. `model_calls` stores provider metadata, token counts, latency and cost, never the
   prompt, the student code or an API key.
7. `spring.flyway.out-of-order=true` lets the three flows merge their own `V5+`
   migrations in any order; a migration never edits a table owned by another flow.

## Changelog

| Version | Change |
| --- | --- |
| 1.0.0 | Initial boundaries for PA#3. |
| 1.1.0 | `findings.code_sha256` and `findings.constraint_text_sha256` for verdict reuse (T91a). |
| 1.2.0 | `labs.cost_cap_usd`, the TA's own model cost cap of a lab (T135). |
| 1.3.0 | V12 adds a nullable normalized-source hash for model verdict reuse (T152). |
| 1.4.0 | V15: edits of constraints, and the findings and decisions they cancel (T104). |
