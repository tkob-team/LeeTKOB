# T106/T107 independent review and refinements

Date: 2026-12-21, Asia/Ho_Chi_Minh (UTC+07:00).
Hoang requested one independent agent to review the implementation and refine it.
Exactly one read-only reviewer was used; the primary agent applied changes and
ran checks. The reviewer did not edit files or spawn further agents.

## Findings and resolutions

| Finding | Resolution | Regression evidence |
| --- | --- | --- |
| A late initial/refresh response could overwrite a newer appeal state or update the parent after navigation | Abort superseded/unmounted requests, serialize refreshes, cancel stale reads after creation and key the inner view by submission | Four new `StudentAppeals.refresh.test.tsx` cases failed against the relevant old behavior, then passed after the fixes |
| Acceptance confirmation promised score recalculation despite an existing manual correction | Explain that acceptance removes the deduction while an explicit corrected score stays authoritative; label the student's UUID as an account ID | New `TaAppealsPage.adjustment.test.tsx` checks the confirmation before any mutation |
| The deadline could pass between early validation and INSERT, producing an out-of-window event | Conditional PostgreSQL INSERT uses the same materialized server timestamp for admission and `created_at`; late admission returns 409 with no event | `AppealDeadlineContractTest` initially reproduced 201 instead of 409; final regression simulates the passed earlier check against a now-expired stored window with all other SQL real |

The initial cutoff reproduction waited across the actual cutoff. On re-review,
the reviewer recommended removing that timing dependency. The final test keeps
the 409 and zero-created-event assertions, stubs only the passed early check,
and executes the real PostgreSQL insertion. It no longer depends on runner speed.

No pre-existing test was removed, disabled or weakened. The new regression was
refined for determinism before publication. Existing migrations and dependencies
remain unchanged.

## Re-review and acceptance boundary

The same reviewer checked the fixes and reported no remaining blocker in the
reviewed changes. The review found no clear ownership/class authorization,
terminal-resolution, immutable-audit or score-path mismatch beyond the findings
above. This is a bounded code review, not proof that every defect is absent.

Full root commands are repeated for both PR branches with JDK 25:
`make lint`, `make format-check`, `make typecheck`, `make test`.
Both branches passed all four commands at approximately 20:12:25 UTC+07:00:

| Branch | Backend | Checker | Frontend |
| --- | --- | --- | --- |
| T106 | 245 tests, zero failures/errors, 26 existing opt-in skips | 333 passed | 515 passed, 78 files |
| T107 | 250 tests, zero failures/errors, 26 existing opt-in skips | 333 passed | 519 passed, 80 files |

Hosted CI is verified after pushing the refinements. Real deployment walkthrough,
independent human acceptance and merge remain separate pending steps.
