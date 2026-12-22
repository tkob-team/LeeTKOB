# Hoang's tracker tasks

Source: `LeeTKOB-tracker.xlsx`, sheet `Việc`, inspected 2026-12-21 (Asia/Ho_Chi_Minh).
The workbook remains unchanged. Completion means merged into `main`, green CI and an evidence link.

| Order | Task | Acceptance criteria | State |
| --- | --- | --- | --- |
| 1 | T106 | Per-deduction appeals within seven days of Publish; TA accepts/rejects with reason; no reopening; pre-Publish and ownership guards; actor/time/reason audit; student and TA UI | Implemented locally; pending review, CI, merge and deployment |
| 2 | T107 | TA adjusts a published submission's score with a reason; student sees the new score | Implemented locally; pending review, CI, merge and deployment; follows T106 |
| 3 | T132 | IDOR/BFLA matrix for every ID endpoint: other student, other-class TA, absent UUID, malformed UUID; contract statuses | Deferred until PA5 submission |
| 4 | T165 | CI rejects unapproved modifications to existing tests | Deferred until PA5 submission |
| 5 | T108 | One required approval and stale-approval dismissal on main | Deferred by tracker until after PA5 submission |
| 6 | T104 | After opening, constraints cannot be added or penalties increased; history and rechecking | Pending |
| 7 | T110 | Deployed TA/student E2E through creation, submission, checking, review, Publish and appeal | Pending deployment |
| 8 | T147 | Student registration, fixed STUDENT role, login-equivalent limits, invitation join | Pending |
| 9 | T148 | Admin provisions TA with a temporary password shown once and mandatory first-login change | Partly done: `POST /admin/users` and its form create TA and student accounts with a password shown once ([contract](../contract/admin-users.md)), implemented by Hiep, merged in [PR #145](https://github.com/tkob-team/LeeTKOB/pull/145). The mandatory first-login change is Pending |

Review assignments, not implementation ownership: T159, T162, T163, T135,
T166 and T156. Review artifacts when available; never self-approve a PR or
claim another person's implementation is complete without evidence.

PA5 work takes priority. T132/T165 are scheduled after PA5 submission;
T104/T110/T147/T148 are optional PA6 work according to the tracker.
Hoang confirmed in chat on 2026-12-21 that PA5 has not been submitted.
T148 is Hoang's task; on 2026-12-22 Hoang agreed that Hiep implements the small first part.

Review order: [T106 PR #126](https://github.com/tkob-team/LeeTKOB/pull/126), then
[T107 PR #127](https://github.com/tkob-team/LeeTKOB/pull/127). T106's hosted CI
passed, including sandbox and secrets, on
[run 50804974721](https://github.com/tkob-team/LeeTKOB/actions/runs/50804974721).
Neither task is Done until review/merge and the remaining deployed acceptance check.

T159 review on 2026-12-21 around 19:55 UTC+07:00: PR #125 is merged. `sh deploy/check-release.sh`
passed locally with fake commands, including release tagging, version mismatch,
rollback and refusal of dirty state. The real VM evidence sheet
`docs/pa5/rollback-check.md` still says **not run yet**; this does not establish
the tracker's mandatory real rollback run.
