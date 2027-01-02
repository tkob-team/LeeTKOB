# Self-assessment - PA#6 - 23120255-23120262-23120264

Team total we claim: **__ / 100** (build + workflow)

## 1. Who did what

| Student ID | Full name | Share (%) | What this member did (commits, files, log entries) |
|---|---|---|---|
| 23120255 | Lê Tấn Hiệp | TBD | Review/Publish, checker verification and cost cap, load, release and PA5 evidence (PRs #82, #89, #137, #141, #147). |
| 23120262 | Tống Dương Thái Hoà | TBD | Judge queue, sandbox classification and the exit 137 follow-up, observability, migration safety, TA limit causes, Vietnamese model reasons, false-positive investigation and normalized verdict reuse (PRs #25, #72, #92, #113, #117, #133, #134, #135, #136, #150, #151, #152, #154, #156, #163, #166). |
| 23120264 | Nguyễn Phúc Hoàng | TBD | Accounts/classes UI, eval gate, appeals and grade adjustment (PRs #14, #126, #127, #148; T119 in AI-LOG.md). |

Total: TBD (must equal 100). Agreement from all three members is pending.

## 2. The final build - 60

| # | Feature | Max | Points |
|---|---|---|---|
| F1 | Accounts, roles and classes | 4 |  |
| F2 | A lab with tests and constraints | 4 |  |
| F3 | Submit and judge, in real time | 7 |  |
| F4 | The sandbox | 8 |  |
| F5 | Hard rules first | 6 |  |
| F6 | The model judges the semantic constraints | 6 |  |
| F7 | Guardrails on the model's output | 6 |  |
| F8 | The review queue and Publish | 6 |  |
| F9 | Published marks and appeals | 4 |  |
| F10 | The checker command and the eval gate | 5 |  |
| F11 | Logs, metrics and traces | 4 |  |
| | **Build total** | **60** | |

## 3. Our LLM workflow - 40

### W1. One real change, through the whole workflow - 16
The change we present is T134, independent verification of a semantic violation before the
system can deduct points. [#78](https://github.com/tkob-team/LeeTKOB/pull/78) introduced the
second call. [#81](https://github.com/tkob-team/LeeTKOB/pull/81) reverted two prompt changes
that caused a wrongful deduction, and [#82](https://github.com/tkob-team/LeeTKOB/pull/82)
kept the verifier independent of the first call's reason. The
[T184 evidence](t184-workflow-evidence.md) links the briefs, base commits, eval runs and AI-LOG.

| # | What we show | Max | Points |
|---|---|---|---|
| W1.1 | The brief we gave the assistant: goal, constraints (files it may touch, tests it must not edit), how we knew it was done | 4 |  |
| W1.2 | The commit before the handoff, so `git diff` isolates what the assistant changed | 2 |  |
| W1.3 | The check that ran after the assistant's change (tests, CI, script) and its result | 4 |  |
| W1.4 | What we changed or rejected in the assistant's code, and why | 4 |  |
| W1.5 | The `AI-LOG.md` entry for this change (*Changed / Rejected*), matching the commits | 2 |  |

### W2. Checks that catch the assistant - 12

W2.2 uses T126, which exercised a known gap in the T73 hard rules. See the red and green runs
in the [evidence index](t166-evidence-index.md#llm-workflow-evidence-40-points). For W2.1, use
the run of the actual demo SHA. For W2.3, record the T165 guard if it is ready; the current
written rule alone supports partial credit.

| # | What we show | Max | Points |
|---|---|---|---|
| W2.1 | The test run of the commit you demo (CI run or saved log), green - or which tests are red and why | 4 |  |
| W2.2 | One time a check went red because of the assistant, and the commit that fixed it | 4 |  |
| W2.3 | How we stop the assistant editing the tests to make them pass (a rule, a diff check, a CI step, or a time we caught it) | 4 |  |

### W3. Our instructions to the assistant - 6

Use the project instructions, the UI whole-flow rule added after the #141 incident, and
the existing-test rule that prevented changing assertions to rename a button.

| # | What we show | Max | Points |
|---|---|---|---|
| W3.1 | Our instructions file (`CLAUDE.md`, rules file, brief template), specific to this project | 2 |  |
| W3.2 | A change to that file after an incident, with the commit | 2 |  |
| W3.3 | One line in that file that prevented a later mistake | 2 |  |

### W4. Decisions we kept for ourselves - 6

Use the T134 Changed/Rejected lines, Hiệp's approval of the T135 V11 migration, and his
hand-written record of creating and entering model API keys.

| # | What we show | Max | Points |
|---|---|---|---|
| W4.1 | Real *Changed / Rejected* lines in `AI-LOG.md`, matching commits | 2 |  |
| W4.2 | One human gate: a part the assistant was not allowed to decide (roles, database migration, payment, secrets), and who approved it | 2 |  |
| W4.3 | One task we chose not to give the assistant (`Tool: none`), and why | 2 |  |

| Part | Max | Points |
|---|---|---|
| Build total | 60 | |
| Workflow total (W1–W4) | 40 | |
| **Team total** | **100** | |

## 4. What does not work yet

- PA#6 was still undeployed at the 2027-01-02 review. T183/T115 must record the deployed SHA,
  demo walkthrough and matching CI. The team still needs to verify Grafana viewer access and
  the live log, trace and alert evidence.
- T135 per-lab cap and T190-T192 hard-rule fixes are on `main`. Their affected user flows
  still need a check on the deployed PA#6 version.
- The T165 test-edit guard and T132 authorization coverage remain open. First-login password
  change and student self-registration are still tracked in T148 and T147.
- The T173 diagnostic dataset did not establish which cases produced the two deductions
  reported on the PA#4 examiner's held-out set.

The [evidence index](t166-evidence-index.md) links the supporting material for every row.
Scores and shares require team agreement. Hiệp owns T194, the final PDF and submission
by 2027-01-05 22:00 ICT.
