# T164 PA#5 criterion 2 deployment walkthrough handoff

Operator: Hiep. Status: prepared; the live walkthrough and recording have not been run.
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
T160/T161. Update PA5.md with the continuous post-tag recording link. Until the operator completes
this checklist, criterion 2's deployment acceptance is pending.

## Related review evidence before handoff (2026-12-22 ICT)

- PR #131: reviewed student status contract 1.5.0 and its optional `tests[].cause`. On the
  T161 integration branch, `mvnw.cmd -B -ntp -Dtest=LimitCauseContractTest,DockerJudgeLimitCauseTest test`
  completed at 04:23:45 ICT, 13 tests passed, zero failures/errors/skips. The deployment captions
  still require the separate regression walkthrough above.
- PR #124: read the AGENTS.md diff, including atomic commits, evidence for external configuration
  and manual checks with timestamps, and preservation of existing tests. These rules guided the
  T160/T161/T162/T164 work.
- PR #132 (T102): `node --test load/run.test.mjs` ran local at approximately 04:11 ICT; 11 tests
  passed. This checks the runner's pacing, credential derivation, retries, reports and prepare
  command. The 80-student deployment load results belong in `load/RESULT.md` after Hiep runs it.
