# T115 PA#6 demo rehearsal

Rehearse on the PA#6 deployment after T183. The 2027-01-02 12:12 ICT preflight returned
`67103f2` from `/api/version`, the PA#5 release. The PA#6 rehearsal is pending.

## Before the call

- Pick a screen-share lead and a backup. Each F row needs an agreed operator who did not author
  that feature. Fill in the operator column before starting.
  Name the backup operator, confirm their checkout SHA, have them confirm local key setup and all needed account sessions, and rehearse switching to their screen.
- Start from a cold load on the demo computer. Keep the admin, the owning TA, the other-class TA
  and both student accounts signed in in separate browser contexts. Use a dedicated synthetic class.
  Share the whole screen in Meet.
- Keep the tests, checker command, required eval check, logs, trace, dashboard, SLO and alert ready.
  Open the [T184 workflow evidence and four-minute script](t184-workflow-evidence.md) and
  the [PA5 fallback recording reference](../../PA5.md#6-walkthrough-post-mortem-and-video).
- Reuse the [sort-merge statement and tests](../../eval/dev/problems/sort-merge). Create the demo lab
  and submissions during the walkthrough. Use the [two constraint definitions](../../eval/dev/problems/sort-merge/constraints.json)
  with their separate deductions. Student 1 uses [s01](../../eval/dev/solutions/sort-merge/s01.cpp)
  (compliant); student 2 uses [s04](../../eval/dev/solutions/sort-merge/s04.cpp) (correct output using
  a library sort). Use a deadline long enough for both submissions, short enough to reach the
  review queue within rehearsal time. Keep the appeal window open.

## Slot sequence and evidence

1. **Version check, 1 minute.** Show `/api/version` or the footer and the demo checkout's
   `git log -1 --format=%H`. Record both full SHAs, the pushed commit link and its CI run.
   If the SHAs differ, pause the rehearsal and resolve the version before using its results for PA#6.
2. **Product flow, about 7 minutes.** Create the lab, submit as both students and keep the queued
   to final transition visible. Try an appeal before publishing. After the deadline, open the queue,
   try Publish with a pending review, resolve the queued findings and publish. Open both marks,
   send and resolve an appeal, then find student 2's submission in logs and traces. Keep the
   supporting checks below ready to show around the main flow.
3. **Workflow, 4 minutes.** Use T184 and open the chosen artifacts on the shared screen. Use the
   CI run from step 1 for W2.1. Confirm the W2.3 evidence before treating it as checked.
4. **Rehearsal handoff.** Save timestamps with time zone, the lab/submission identifiers and
   sanitized evidence. Use the F rows below to collect each result while the screen is shared.

| Row | What the operator shows | Operator | Result and evidence |
| --- | --- | --- | --- |
| F1 | Admin/TA/student screens, class membership and the other-class TA denied the lab and queue. | Pending | Pending |
| F2 | New lab in the TA's class with a statement, test cases, a hard rule and a semantic constraint, each with its deduction. | Pending | Pending |
| F3 | Queue to final on the student page without a reload. Keep the exactly-once worker-restart evidence ready for Q1. | Pending | Pending |
| F4 | Demo SHA's sandbox CI and the tests for M1-M9. Use the project test fixtures when the examiner asks for one. | Pending | Pending |
| F5 | Library sort caught, rubric traps stay clear and the call log shows zero model calls for the hard-rule constraint. | Pending | Pending |
| F6 | Real semantic verdict and evidence. Show the sanitized fields supplied to the model, and the TA-configured deduction. | Pending | Pending |
| F7 | Tests for schema/evidence/timeout, plus low-cap reason and injection result (`violation` or `unsure`). | Pending | Pending |
| F8 | TA sees the server sample, queued findings and evidence. Early Publish is refused. Review, Publish, then show the student mark. | Pending | Pending |
| F9 | Early appeal is refused. After Publish submit an appeal, show a TA decision (who, when, why) and the resulting student view. | Pending | Pending |
| F10 | Checker writes predictions with `MODEL_OFF=1`; show dev/own eval and the required check on main. | Pending | Pending |
| F11 | One new submission ID ties together logs and trace through queue, sandbox, checker and model. Show dashboard, SLO and alert. | Pending | Pending |

## Rehearsal record

| Item | Value |
| --- | --- |
| Date, time zone, operators | Pending |
| Deployment URL and full SHA | Pending |
| Demo checkout SHA and CI run | Pending |
| Synthetic lab and submission IDs | Pending |
| Screen-share / recording reference | Pending |
| Failed or deferred rows, owner and next check | Pending |

Use the final run to update the evidence for F1-F11 and W2.1 in T166/T184. If the VM is unavailable,
use the PA5 recording only as the rubric's fallback, with the affected rows marked accordingly.
