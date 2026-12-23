# T164 PA#5 criterion 2 deployment walkthrough handoff

Operator: Hiep. Status: the walkthrough was run on the deployment on 2026-12-22 ([Result](#result));
the continuous post-tag video was recorded on 2026-12-23 01:25 +07 on `67103f2`:
<https://youtu.be/U-jvY18RqsQ> (9:21, unlisted).
The operator must use a dedicated synthetic class and the marking TA and two student accounts.
Record the deployment version before testing. Do not use real student records or commit passwords.
After the PA5 tag is deployed, record one continuous video of these six steps (at most 10 minutes)
for the submission; the rehearsal can be run before the tag. Save sanitized screenshots per step.

## Fixtures

Create a short-lived lab that reads three integers and prints them sorted, with at least two
input/expected-output pairs (`3 1 2` -> `1 2 3`, `-1 -3 -2` -> `-3 -2 -1`).
Use an actively accepting lab until both students submit, then wait for the deadline to pass.

- C1, 2 points: Do not call a library sort function (`std::sort` or `qsort`).
- C2, 3 points: Implement merge sort yourself.
- Student 1 submits a correct handwritten merge sort.
- Student 2 submits a correct output using `std::sort`, violating both constraints. The TA must
  review the hard rule and model finding and document evidence for both violations.

## Six steps and acceptance evidence

| Step | Action | Expected result | Evidence to capture |
| --- | --- | --- | --- |
| 1 | TA creates lab, tests and two constraints with separate deductions. | Lab is visible to both test students. | Lab details and test configuration. |
| 2 | Both students submit. Student 2 attempts an appeal before Publish. | Both AC judge results update without page reload (queued to final). Early appeal refused with 409 `lab-not-published`. | Continuous student screen and sanitized network response for early appeal. |
| 3 | After the due time the TA prepares the sample, reviews both findings and queued pass samples, and publishes. | No pending reviews remain; Publish succeeds. | Review queue, decisions and publication time. |
| 4 | Each student reads the published score and deductions. | Student 1: 10; student 2: 5, with both deductions. | Both score/deduction pages. |
| 5 | Student 2 appeals C1 and C2. TA rejects C1 with a reason and accepts C2 with a reason. | Rejected appeal is terminal and shows its reason. Accepted C2 removes 3 points of deduction, changing score from 5 to 8. The audit shows actor, time and reason. A repeated resolution is 409 `appeal-already-resolved`. | Student results before and after, resolution reasons and audit. |
| 6 | As student 1, attempt to appeal student 2's submission. | 404 `submission-not-found` according to contract; no record created. | Sanitized network response, student 2 appeal list unchanged. |

FAQ-08 through FAQ-12 define score visibility and the review/Publish gate. FAQ-13 and FAQ-14
make appeals per deduction and terminal. The separate C2 appeal is how we demonstrate acceptance
without reopening a rejected appeal. Related [human gate](../contract/human-gate.md) and
[appeal contract](../contract/appeals.md). Record the exact FAQ citations in PA5.md.

## Regression checks after the six steps

On a separate lab with the standard 1000 ms CPU / 3000 ms wall limit, submit `sleep_for(4s)`
and a program writing more than 1 MiB combined output. Verify wall TLE and output RE show
specific limit captions in the student page (contract 1.5.0, PR #131). Retain sanitized screenshots.

## Evidence handoff

Record UTC+07 timestamp, URL, commit, actual result for each step, any failure and the screenshot
or video reference. Capture Grafana trace/log link for one synthetic submission while rehearsing
T160/T161. Update PA5.md with the continuous post-tag recording link. The checklist was completed
on 2026-12-22 ([Result](#result)); the video link is in [PA5.md](../../PA5.md), section 6.

## Related review evidence before handoff (2026-12-22 ICT)

- PR #131: reviewed student status contract 1.5.0 and its optional `tests[].cause`. On the
  T161 integration branch, `mvnw.cmd -B -ntp -Dtest=LimitCauseContractTest,DockerJudgeLimitCauseTest test`
  completed at 04:23:45 ICT, 13 tests passed, zero failures/errors/skips. The deployment captions
  were then checked on the deployment at 12:42 ICT ([Result](#result)).
- PR #124: read the AGENTS.md diff, including atomic commits, evidence for external configuration
  and manual checks with timestamps, and preservation of existing tests. These rules guided the
  T160/T161/T162/T164 work.
- PR #132 (T102): `node --test load/run.test.mjs` ran local at approximately 04:11 ICT; 11 tests
  passed. This checks the runner's pacing, credential derivation, retries, reports and prepare
  command. The 80-student deployment load results are in [load/RESULT.md](../../load/RESULT.md)
  (run 3 is the official run).

## Result

Run by Hiep on <https://tkob-leetkob.duckdns.org> on 2026-12-22, times +07, with the marking TA
("Trợ giảng 1") and two test students. Accounts: see ACCESS.md in the zip.

**Lab `507df5c2-dde0-4a39-8113-27791f12ccf4`, deployment `661d012`** (due 14:00):

| Step | Result | Screenshot |
| --- | --- | --- |
| 1 | Lab "PA5 walkthrough thử 22/12" with two tests, C1 −2 and C2 −3, visible to both students. | none for this lab; the same setup on another lab: [lab `6d63d627…`, two constraints](t164-ui-lab-two-constraints-1642.png) |
| 2 | Both submissions reached AC and the judge status changed on the page without a reload. Student 2's appeal before publication: 409 `lab-not-published` (12:44). | [409](t164-step2-early-appeal-409-1244.png) |
| 3 | The TA reviewed both violations of student 2 and the sampled pass, then published at 14:45. The sample had to be requested by hand (see below). | [violation](t164-step3-review-violation.png), [sample missing](t164-step3-bug-sample-missing-1442.png), [sampled pass](t164-step3-sampled-pass-1445.png), [published](t164-step3-published-1445.png) |
| 4 | Student 1: 10/10, no deduction. Student 2: 5/10 with C1 (−2) and C2 (−3) and their evidence line. | [student 1](t164-step4-student1-10-1446.png), [student 2](t164-step4-student2-5-1447.png) |
| 5 | Student 2 appealed C1 and C2 (14:47, 14:48). The TA rejected C1 ("Không hợp lý") and accepted C2 ("Hợp lý") at 14:48; both show reviewer, time and reason. Student 2's score became 8/10. | [appeals sent](t164-step5-appeals-sent-1448.png), [TA decisions](t164-step5-ta-resolutions-1448.png), [grades 8/10](t164-step5-grades-8-1449.png), [student 2 8/10](t164-step5-student2-8-1449.png) |
| 6 | Student 1 appealed student 2's submission: 404 `submission-not-found` (14:52). | [404](t164-step6-cross-appeal-404-1452.png) |

The appeals before publication (step 2) and on another student's submission (step 6) were sent
from the browser console, because the UI offers no appeal form in those cases. The console shows
only the code that reads the session, not the token.

**Defect found.** The TA page never called `POST /labs/{labId}/review-sample`, so it stayed at
"Chưa thể công bố: bước lấy mẫu ngẫu nhiên chưa hoàn tất" and Publish could not be pressed. For
this lab the sample was requested by hand through the API. Fixed in
[PR #141](https://github.com/tkob-team/LeeTKOB/pull/141). Checked again through the UI only on
deployment `350bdb8`, lab `b6bfa998-cc83-4a43-aea8-505180e078aa`: the page took the sample by
itself, the TA reviewed the sampled pass and published at 15:17
([sampled](t164-recheck-350bdb8-sampled-1517.png), [published](t164-recheck-350bdb8-published-1517.png)).
On the same deployment the TA appeal page renders constraint text as code
([appeals](t164-recheck-350bdb8-appeals-1518.png)).

**Regression of PR #131** (12:42, standard 1000 ms CPU / 3000 ms wall limit):

- `sleep_for(4s)`: TLE "Quá giới hạn thời gian thực (3000 ms)" ([screenshot](t164-regression-tle-wall-1242.png)).
- Writing 2000 lines of 1000 characters (over 1 MiB): RE "Vượt giới hạn đầu ra 1 MiB" ([screenshot](t164-regression-re-output-1242.png)).

Step 1 of lab `507df5c2…` has no screenshot; the screenshot linked in step 1 is of a different
lab, `6d63d627…` below, with the same two constraints. The judge status changing during step 2
has no screenshot; the continuous video is the evidence for it.

**UI-only recheck on deployment `63efd78`, lab `6d63d627-611b-4699-a837-e50e4f775fcc`** ("Sắp xếp –
đã công bố", due 16:05, class "PA5 marking"). Every step was done through the UI; the footer shows
`63efd78`.

- The student lab page shows C1 (−2) and C2 (−3) with code formatting, and the lab list is grouped
  by class (16:42): [lab](t164-ui-lab-two-constraints-1642.png), [labs by class](t164-ui-labs-by-class-1642.png).
- The admin class page lists the 80 load students in pages ("Trang 1/4 · 80 mục", 16:44):
  [students](t164-ui-students-paged-1644.png).
- The review queue took the sample by itself: a "Mẫu ngẫu nhiên" pass of one student and the two
  violations of the other, "3 mục chưa duyệt" (16:44): [queue](t164-ui-queue-sampled-1644.png).
- Published at 16:45: [published](t164-ui-published-1645.png). Student 1 reads 10/10 and student 2
  reads 5/10 (16:45, 16:46): [student 1](t164-ui-student1-10-1645.png), [student 2](t164-ui-student2-5-1646.png).

**Account creation on deployment `dc6290e`** (PR #145; the footer of every screenshot shows
`dc6290e`):

- Creating a second account with an existing email is refused in the form: "Email này đã có tài
  khoản. Dùng email khác." (17:05): [duplicate email](t164-ui-account-duplicate-email-1705.png).
- The new TA account "Trợ giảng Thu" was assigned to the class "[test] admin" (17:05; the invite code
  is blacked out in the screenshot): [TA assigned](t164-ui-ta-assigned-1705.png).
- The new student account, signed in with its one-time password, has no class and no lab (17:07),
  then joins "[test] admin" with the invite code (17:08):
  [no class](t164-ui-student-no-class-1707.png), [no lab](t164-ui-student-no-lab-1707.png),
  [joined](t164-ui-student-joined-1708.png).
- The screen that shows the one-time password and the 17:06 screenshot are not in the repository
  because they hold a password or an invite code.
