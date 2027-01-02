# T110 deployed TA and student flow

PA#6 execution is pending T183. The version endpoint on 2027-01-02 ICT still returned
`67103f2`, the PA#5 tag. This procedure records results for a new lab on the confirmed PA#6 build.

## Setup

- Use a dedicated synthetic class taught by the test TA and two synthetic students enrolled in it.
  Use separate sessions for the TA and each student. Create a fresh lab with a future due time that
  gives both students time to submit. Keep the browser Network panel available when gathering
  evidence. Remove auth headers, cookies and real student data from saved captures.
- Capture the full SHA from `GET /api/version` before and after the run. Match it to the commit
  released in T183 and to its CI run. Record the URL, full SHA, time zone, operator, lab ID and the
  two submission IDs. Stop if the version changes mid-run.
- Use the [sort-merge statement and cases](../../eval/dev/problems/sort-merge), and configure
  [C1 and C2 with 3 and 4 points respectively](../../eval/dev/problems/sort-merge/constraints.json).
  Student 1 submits [s01](../../eval/dev/solutions/sort-merge/s01.cpp). Student 2 submits
  [s04](../../eval/dev/solutions/sort-merge/s04.cpp). Both should pass the judge cases.
  The reference outcomes are `pass/pass` for s01 and `violation/violation` for s04.
  Model output is part of the observation. Capture any mismatch before correcting it in TA review.
- The test uses two actual deductions to exercise accepted and rejected appeal decisions separately.
  If the checker proposes a different verdict, record the original verdict, reason, evidence and
  final TA decision. Preserve that discrepancy as a finding even if the score flow then succeeds.

## Cases and evidence

| Case | Action through the deployed flow | Expected result | Required evidence |
| --- | --- | --- | --- |
| 1. Create and read | TA creates the lab and saves its tests and two constraints. Both students open the lab, then reload. | The statement and saved configuration persist. Both enrolled students can open it. | Lab ID, saved TA configuration and student view. |
| 2. Submit and judge | Each student submits the assigned source. Keep the result page open. | Both go from queued to accepted without a reload. At this point the students cannot see unpublished deductions. | Submission IDs, transition timestamps or video, sanitized status event and both accepted results. |
| 3. Early appeal | On student 2's submission, verify that the unpublished view offers no appeal. Confirm the A1 response with the repository's existing QA method. | The server returns `409 lab-not-published`; the student sees no deductions or appeal record. | Unpublished view and sanitized status/problem code. |
| 4. Sample, block, review | After the due time and final checks, the TA opens review. Attempt Publish with a queued finding undecided. Review the queued pairs, including the server-sampled pass when present. | The UI automatically requests the sample, and every violation and unsure plus the server sample appears. Publish rejects an undecided queue with `409 review-incomplete`. Each decision renders after refresh. | Queue before/after, sample request, blocked response, evidence lines and configured deductions. |
| 5. Publish | TA publishes once every queued finding is reviewed. Both students reload their marks. | Student 1 sees 10. Student 2 sees 3 when both the 3- and 4-point findings are kept. Publication is persistent. | Confirmation and both marks with the published deductions. |
| 6. Appeal and decide | Student 2 appeals C1 and C2. The TA rejects C1 with a reason and accepts C2 with a reason. Reload both student marks. | Each creation returns 201. C1 stays deducted, C2 is removed and student 2's mark is 7. Student 1 remains at 10. The decision records show who, when and why. | Two appeal IDs, both outcomes, decision metadata and marks before/after. |
| 7. Persist and trace | Reload the TA review and both student sessions, then find student 2's logs and trace by submission ID. Check the deployed SHA again. | The final states survive refresh. The trace is tied to the tested submission; the SHA matches the preflight. | Durable views, sanitized trace link and final `/api/version`. |

Use [the human-gate contract](../contract/human-gate.md) and [appeal contract](../contract/appeals.md)
for statuses and expected field values. The normal flow goes through the UI. Use a contract check
for the forbidden transition when the UI correctly disables or omits the action. The
[PA5 execution record](../pa5/t164-walkthrough-handoff.md#result) is a worked example.

## Preflight evidence, 2027-01-02 ICT

At 12:12 ICT, the deployment endpoint returned HTTP 200, commit
`67103f2a9db9c7386780fb5ec362850e15c8e6ec` and build time `2026-12-22T15:54:08Z`.
The SHA matched `pa5^{commit}`, so none of the seven PA#6 cases was run.

For fixture verification, both s01 and s04 compiled locally with GCC 15.2.0 and
`-std=c++17 -O2`. Each passed the seven `sort-merge` inputs from the repository (14/14
executions), with output compared after whitespace normalization. This confirms the fixture
expected judge outputs. PA#6 browser, worker, checker and persistence results remain pending.

## Execution record

| Field | Value |
| --- | --- |
| Time, operator and deployed SHA | Pending |
| Lab, submissions and appeals | Pending |
| Cases 1-7 | Pending |
| Failures, evidence link and owner | Pending |

Record actual results per case with the links or file names of the redacted captures. Link any
unexpected checker verdict or application behavior in T166 alongside the affected feature row.
