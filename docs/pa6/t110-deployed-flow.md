# T110 deployed TA and student flow

The procedure below was used for the first PA#6 release. The [execution record](#execution-record)
contains the actual deployed results and the remaining telemetry check.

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

Executed on 2027-01-02, 17:43 to 17:50 ICT (UTC+07) using Playwright and three
isolated sessions in the synthetic class `Lớp thử nghiệm 1`. The
[deployment version](https://tkob-leetkob.duckdns.org/api/version) returned HTTP 200 and
`12a4507176198176cc3bea6158497f7a43f17bfc` before creation and after reload verification.
[CI for that exact SHA](https://github.com/tkob-team/LeeTKOB/actions/runs/53261706721) passed.

| Test record | Value |
| --- | --- |
| Lab | `[T110] Sort merge 2027-01-02 17:43`, ID `239472d6-ccef-4618-b2a9-b71651883510` |
| Deadline | 17:48 ICT |
| Student 1, fixture s01 | Submission `e6bfc29d-1997-411d-bbbd-14e57110feb1` |
| Student 2, fixture s04 | Submission `62cc56e3-c8e2-4645-b724-e7732f7491e2` |
| Appeals | C1 `4107411b-0252-488d-baa4-181fe49b42d3`, C2 `27e93db2-15e1-4431-bb80-53d3427610cf` |

| Case | Status | Observed evidence |
| --- | --- | --- |
| 1. Create and read | Pass | Lab creation returned 201 with seven test cases and deductions C1=3 and C2=4. Both students opened the lab and still saw it after reload. |
| 2. Submit and judge | Pass | Both POSTs returned 201 at 17:44. Both pages showed queued, grading and AC without reload, with AC observed at 17:44:25 ICT. No published deductions were visible. |
| 3. Early appeal | Pass | The unpublished view had no appeal form. An authenticated A1 contract check on student 2's own test submission returned `409 lab-not-published`. |
| 4. Sample, block, review | Pass | The UI requested sampling and received 200 after the deadline. The pending set held student 2's C1 and C2 violations and a sampled C2 pass from student 1. Both violation findings cited line 11. The disabled Publish control matched `409 review-incomplete` with 3 pending reviews on the server. All three TA review writes returned 200 and the saved reasons were visible after reload. |
| 5. Publish | Pass | The Publish response returned 200 at 17:48:51 ICT. Student 1 saw 10/10 and student 2 saw 3/10 with both deductions. [Published TA queue](t110-run/ta-published-review.png) |
| 6. Appeal and decide | Pass | Both appeals returned 201. TA resolution returned 200 for each. C1 was rejected and C2 accepted. Reviewer, reason and resolution time were visible after reload. Student 2 rose from 3/10 to 7/10 with only C1 deducted, while student 1 remained at 10/10. [Final student view](t110-run/student-result-7.png) |
| 7. Persist and trace | Pass | TA publication and both student results survived reload. The VM still served the exact original SHA. The same submission produced 18 Loki events and a 22-span Tempo trace across the API, judge worker and checker worker. [Sanitized readback](t110-run/observability.json) |

Grafana initially returned HTTP 503 at 17:46 ICT. At 17:50, it was responding and Explore
required sign-in. Readback then succeeded through the authorized Grafana session. Loki queried
17:43 to 17:51 ICT for the student 2 submission. All 18 events matched that submission, including
queue intake, sandbox compilation and runs, judgment, and checker/model activity. Tempo returned
a single matching trace with 22 spans: 1 API, 11 judge worker and 10 checker worker. The 21 child
spans linked to parents present in the trace. The [filtered JSON](t110-run/observability.json)
includes the query, exact query window, readback timestamp and trace ID.
[Inspect the trace in Grafana](https://fondmoss2861.grafana.net/api/datasources/proxy/uid/grafanacloud-traces/api/traces/62cc56e3c8e24645b724e7732f7491e2)
with authorized stack access.
