# Student submission and polling

Status: 1.6.0 (labs by class). Owner of this flow: Hoà. Version 1.3.0 adds published lab scores and final
deductions after TA publication (T120). Version 1.3.1 applies the latest TA decision to every
finding, including findings that were not in the mandatory review queue.
Version 1.3.2 excludes deductions with accepted [appeals](appeals.md) from both
published score paths and the student's effective deduction list. Rejected and
pending appeals keep the deduction. Original findings and review events remain unchanged.
Version 1.4.0 applies the latest explicit [grade adjustment](grade-adjustments.md)
in both score paths. A published counted result includes the latest
`gradeAdjustment: {score, reason, adjustedAt}` when present; otherwise the field
is omitted. The effective deduction list remains independent of a manual score.
Version 1.5.0 adds an optional `cause` to each test result: the sandbox limit that ended the run.
Verdicts and scores do not change.
Version 1.6.0 adds `classId` to each lab of `GET /student/labs`, so a client can group the list by
class. The labs listed, their order and their scores do not change.

## GET /student/labs

Requires a registered student with a valid JWT. Returns an array of labs for the
student's current class memberships, newest `opensAt` first. Labs of classes the student is not a
current member of are never listed. The response uses `Cache-Control: no-store`.

| Field | Meaning |
| --- | --- |
| `id` | Lab UUID |
| `classId` | UUID of the lab's class, one of the classes in the student's `GET /classes` ([classes](classes.md)). *(1.6.0)* |
| `title` | Lab title; a legacy lab can have a null title. |
| `latestSubmissionId` | The student's latest submission received before the deadline (the counted one, FAQ-02); null when there is none. |
| `opensAt`, `dueAt` | RFC 3339 UTC with milliseconds (`2026-12-01T16:59:59.000Z`). Present also for a lab that has not opened yet. *(1.1.0)* |
| `latestVerdict` | Test verdict of `latestSubmissionId` (AC, WA, TLE, MLE, RE, CE); null when there is no submission or it is still queued or grading. *(1.1.0)* |
| `published` | True once the lab has been published by a TA. *(1.3.0)* |
| `score` | Final score (0–10) for the student's counted submission; omitted before publication or when the student has no counted submission. *(1.3.0)* |

The list never includes the statement, tests, findings or deductions. A lab that has not opened
yet shows its times only; its statement stays behind `GET /labs/{labId}` (409 `lab-not-open`,
[lab authoring](lab-authoring.md)).

## GET /labs/{labId}/submissions/{submissionId}

Requires the student who owns the submission and is still a member of the lab's
class. A missing submission, mismatched lab or inaccessible submission returns
404 `submission-not-found`. An invalid UUID returns 400 `invalid-request`.
Unauthorized roles get 403 and unauthenticated requests get 401.

The response uses `Cache-Control: no-store` and contains:

| Field | Meaning |
| --- | --- |
| `id` | Submission UUID |
| `status` | `queued` until claimed, `grading` with a live lease, `completed` once a result is stored. An expired claim is queued again. |
| `counted` | True for the latest submission received before the deadline for that lab and student, independent of its verdict. Equal receipt timestamps are ordered by submission ID. |
| `verdict` | Null while queued or grading. Otherwise AC, WA, TLE, MLE, RE or CE. |
| `tests` | Ordered `{number, verdict, cause?}` objects. Empty before completion or on CE. |
| `tests[].cause` | Optional *(1.5.0)*. The sandbox limit that ended this test: `cpu` or `wall` (verdict TLE), `memory` (MLE), `output` (RE: more than 1 MiB of stdout and stderr together). Absent when no limit ended the run (AC, WA, an RE from the program itself) and in results stored before 1.5.0. A client that does not know the field can ignore it. |
| `publishedAt` | RFC 3339 UTC publication timestamp; present only when the lab is published and `counted` is true. *(1.3.0)* |
| `score` | Final score `max(0, 10 - sum(deduction))` (or `0` for non-AC); present only when the lab is published and `counted` is true. *(1.3.0)* |
| `deductions` | Final `violation` deductions (`{code, text, deduction, evidence, reason}`); present only when the lab is published and `counted` is true, and empty for non-AC submissions. *(1.3.0)* |

Before publication (or when `counted` is false), `publishedAt`, `score`, `deductions`, checker
findings, proposed verdicts, `unsure`, sampling flags, `reviewerId` and audit history are never
present in the response. After publication, only final `violation` deductions are exposed for the
counted submission. The latest TA decision overrides the checker proposal for every finding,
including a finding that was not queued; without a TA decision the checker proposal remains final.
Rejected proposals, `unsure`, pass sampling, `reviewerId` and audit events remain omitted. A later
on-time WA is counted even if an earlier attempt was AC.
Example of `tests` for a program that sleeps past the wall limit on test 2 and writes more than
1 MiB on test 3 (overall verdict TLE, the verdict of the first failed test):

```json
"tests": [
  { "number": 1, "verdict": "AC" },
  { "number": 2, "verdict": "TLE", "cause": "wall" },
  { "number": 3, "verdict": "RE", "cause": "output" }
]
```

The judge hands off successful AC results as specified in
[PA3 data boundaries](pa3-boundaries.md). The submission POST and its replay
behavior remain defined in [the intake contract](post-labs-submissions.md).

## Live updates

`GET /labs/{labId}/submissions/{submissionId}/events` uses the same Bearer authentication,
student role and ownership checks as the JSON endpoint. It returns `text/event-stream`,
`Cache-Control: no-store` and `X-Accel-Buffering: no`. Each `status` event contains a JSON
status snapshot. The opening event contains the current state, and later events carry
changes until the verdict is complete. Comment frames keep the connection alive.

A stream ends on completion, token expiry, lost access or after 20 seconds. The client
may fetch the existing JSON status and reconnect. The API returns 503 when all stream
slots are occupied.

## Changelog

| Version | Change |
| --- | --- |
| 1.0.0 | `GET /student/labs` with `id`, `title`, `latestSubmissionId`; student polling. |
| 1.1.0 | `GET /student/labs` adds `opensAt`, `dueAt` and `latestVerdict` for the student lab table. Added fields only. Requested after the PA#3 UI audit (27/11); to be reviewed by Hoà, who owns this flow. |
| 1.2.0 | Adds authenticated SSE verdict snapshots. Existing JSON responses and counted-submission rules remain available for polling fallback. |
| 1.3.0 | Adds `published` and `score` to `GET /student/labs` and `publishedAt`, `score`, `deductions` to `GET /labs/{labId}/submissions/{submissionId}` only after publication for the counted submission (T120). |
| 1.3.1 | Uses the latest TA decision for every finding in both published score paths, including findings outside the mandatory review queue (T133). |
| 1.3.2 | Accepted per-deduction appeals remove their deduction from both score paths and the student deduction list (T106; `AppealContractTest`). |
| 1.4.0 | Explicit grade corrections override computed scores in both paths; the submission result exposes the latest correction reason and time (T107; `GradeAdjustmentContractTest`). |
| 1.5.0 | Adds optional `tests[].cause` (`cpu`, `wall`, `memory`, `output`) so a sleeping program is not reported as a CPU overrun and too much output is not reported as a crash (red team D-01b, D-02; `LimitCauseContractTest`). Added field only. |
| 1.6.0 | `GET /student/labs` adds `classId` so the student page groups labs by class (`SubmissionStatusContractTest.labListNamesTheClassOfEachLab`). Added field only. |

## Contract tests

`backend/src/test/java/com/leetkob/backend/submission/SubmissionStatusContractTest.java`:

| Test | Rule |
| --- | --- |
| `labPickerOnlyListsMembershipAndRemembersLatestSubmission` | Membership only; `latestSubmissionId`; no tests. |
| `labListCarriesTimesAndTheLatestVerdict` | `opensAt`/`dueAt` format; `latestVerdict` null while queued or grading, then the verdict of the latest on-time submission (not an earlier AC); no statement or findings. |
| `labNotOpenYetListsItsTimesButNotItsStatement` | A lab not open yet is listed with its times and no statement; `GET /labs/{labId}` still answers 409 `lab-not-open`. |
| `studentOfAnotherClassDoesNotSeeTheLab` | A student of another class sees only their own class's labs. |
| `labListNamesTheClassOfEachLab` | 1.6.0: a student of two classes gets the right `classId` for each lab, newest `opensAt` first across classes; a lab of a third class is not listed. |
| `latestCountsEvenWhenAnEarlierSubmissionWasAccepted` | Polling: counted rule and omitted fields. |
| `strangersAndWrongLabsDoNotRevealSubmissions` | Polling: 404, 403, 401. |
| `unqueuedFindingsUseTheLatestTaDecisionInBothStudentScorePaths` | The latest TA decision overrides an unqueued finding in both the lab list score and final deduction details. |
| `LimitCauseContractTest.studentSeesTheLimitBehindEachFailedTest` | 1.5.0: `tests[].cause` for `cpu`, `wall`, `memory`, `output`; absent for AC and for an RE without a limit. |
| `LimitCauseContractTest.resultWithoutCausesKeepsItsShapeForTheStudent` | 1.5.0: a result stored without causes has no `cause`. |
| Stream tests | Initial and terminal snapshots, disconnected or expired JWT handling, authorization, and nginx buffering header. |
