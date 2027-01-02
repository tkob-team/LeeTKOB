# Contract: human review gate and lab publication

Status: 1.1.3 (T104 constraint edits). This contract implements FAQ-08 through FAQ-12. The existing
review queue contract remains the source for selecting the counted submission.

The gate has three public HTTP interfaces:

- `PUT /labs/{labId}/findings/{submissionId}/{constraintCode}/review` records one TA decision.
- `POST /labs/{labId}/review-sample` prepares the random `pass` sample once the lab is ready.
- `POST /labs/{labId}/publish` publishes the whole lab once every queued finding has a decision.

All responses use `Cache-Control: no-store`. Only a current TA of the lab's class may call these
interfaces. A TA of another class gets 404 `lab-not-found`. A student gets 403
`forbidden-role`. A malformed UUID gets 400 `invalid-request`.

## 1. Findings that enter the gate

A verdict is one pair of the counted submission and one lab constraint.

- Every `violation` and every `unsure` is queued.
- When the checker changes a proposal before sampling, queue membership follows the new verdict:
  a non-pass is queued and a pass is not queued until the sampler selects it.
- Ten percent of `pass` verdicts in the lab are queued, rounded up. At least one pass is sampled
  when at least one counted pass exists.
- The server chooses the sample from all eligible pass verdicts using the lab's private random
  seed. The selection is independent of queue order and submission order.
- Sampling is idempotent. A sampled pair stays queued. The response never exposes the seed and
  the student never learns that a pair was sampled.
- Sampling is allowed after the deadline when every counted submission has a final judge result
  and every counted AC submission has all findings. Calling it earlier returns 409
  `review-not-ready` and changes nothing.

The fixed seed exists so the selection can be repeated in a contract test. Production creates a
random seed when the lab row is created or migrated.

## 2. Review decision

Request:

```http
PUT /labs/{labId}/findings/{submissionId}/{constraintCode}/review
Authorization: Bearer <TA JWT>
Content-Type: application/json

{
  "decision": "accept",
  "finalVerdict": "violation",
  "evidence": [{"line": 3, "text": "sort(a);"}],
  "reason": "The library sort call violates C1."
}
```

`decision` is `accept`, `reject` or `change`. `finalVerdict` is only `pass` or `violation`.
Validation order after authentication (401), `TA` role check (403 `forbidden-role`), UUID parsing
for `labId` and `submissionId` (400 `invalid-request`), and class-TA lab lookup (404 `lab-not-found`):

1. If the lab is already published (`published_at` is set), return 409 `lab-already-published`.
2. Look up the finding on a counted submission of the lab; if missing, return 404 `finding-not-found`.
3. Any finding on the counted submission may be reviewed before publication. Queue membership
   controls the mandatory Publish gate, not whether a TA may record a correction.
4. Validate request fields (400 `invalid-request`):
   - `reason` is required, trimmed before storage, and must be non-blank.
   - `evidence` elements must each have `line >= 1` and non-null `text`.
   - Size limits: `reason` at most 2000 characters, `evidence` at most 20 elements, each `text` at
     most 2000 characters. None of these texts may hold a control character other than tab, line
     feed and carriage return (U+0000 included).
   - `accept` requires `proposedVerdict` to be `pass` or `violation` (never `unsure`) and
     `finalVerdict == proposedVerdict`.
   - `reject` requires `proposedVerdict` to be `pass` or `violation` (`unsure` must use `change`),
     and `finalVerdict` must be the opposite verdict (`violation` -> `pass`, `pass` -> `violation`).
   - `change` requires `finalVerdict` to be `pass` or `violation` and may resolve `unsure`.
   - Whenever `finalVerdict` is `violation`, `evidence` must contain at least one line.

Every successful call appends an audit event with reviewer, time, proposed verdict, final verdict,
evidence and reason. Repeating a request appends another event because it is another explicit TA
decision. Audit events cannot be changed or deleted. When the constraint is edited before
Publish ([constraint edits](constraint-edits.md)), its findings and events move unchanged to
`cancelled_findings` and `cancelled_finding_reviews`, and the sample has to be prepared again. The latest event is the current decision and
becomes the proposed verdict for validation of the next decision.

The response is 200 with `Cache-Control: no-store` and returns the stored event (`id`,
`submissionId`, `constraintCode`, `reviewerId`, `decision`, `proposedVerdict`, `finalVerdict`,
`evidence`, `reason`, `reviewedAt`). Missing findings are 404 `finding-not-found`.
Invalid combinations are 400 `invalid-request`.

## 3. Publish

Publish is one database transaction. It succeeds only when:

1. the deadline has passed
2. sampling has completed
3. every queued finding for every counted submission has a TA decision.

If the deadline has not passed, return 409 `lab-not-ended`. If sampling has not completed or any
queued finding on a counted submission has no review event, return 409 `review-incomplete` with
`pendingReviews` (at least 1 when sampling has not completed). No partial publication is visible.

The first successful call stores `publishedAt` and `publishedBy` in one locked transaction. A
repeated call returns the original `publishedAt` and changes no review or grade data. Publication
cannot be undone.

For an AC counted submission, score is `max(0, 10 - sum(deduction))`, where each constraint whose
current verdict is `violation` is deducted once. The latest TA decision overrides the checker
proposal for every finding, whether or not the finding was queued. A finding without a TA decision
keeps the checker proposal. A non-AC counted submission has score 0.

After publication, an accepted [appeal](appeals.md) excludes its deduction from
the effective score and student deduction list. Pending/rejected appeals do not.
This does not reopen this review gate or modify its original audit events.
An explicit post-Publish [grade adjustment](grade-adjustments.md) overrides the
computed score; it never changes the deduction list or the pre-Publish gate.

Before publication, student interfaces expose no findings. After publication, students read their
final score and final `violation` deductions through `GET /labs/{labId}/submissions/{submissionId}`
(for their counted submission, defined in [get-student-judge-status.md](get-student-judge-status.md))
and their published status and score through `GET /student/labs`. Only final `violation` deductions
are exposed (`code`, `text`, `deduction`, `evidence`, `reason`); rejected proposals, `unsure`, pass
sampling, `reviewerId` and audit events remain hidden.

## 4. Storage boundary

- `findings.queued_for_review` persists membership of the gate.
- `findings.sampled_for_review` distinguishes the random pass sample for TA labeling.
- `finding_reviews` is an append-only audit table. The latest event supplies the final verdict.
- `labs.published_at` and `labs.published_by` are either both null or both set.
- Once publication columns are set, the database rejects clearing or changing either value.
- `labs.review_sample_seed` supports random selection and deterministic contract tests.
- `labs.review_sampled_at` makes preparation idempotent, including a lab with no pass verdicts.

The checker owns proposed `findings`. The review module owns queue flags, review events and
publication columns. Publishing never rewrites a checker proposal.

## 5. Required contract tests

- A fixed seed samples `ceil(passCount * 0.10)` counted pass pairs and does not choose the first
  rows by insertion or submission order.
- Repeating sampling returns the same persisted sample, including when findings were inserted in
  a different order.
- Every violation and unsure is queued, while unsampled pass pairs are not.
- An unsure cannot be accepted as unsure, and a violation decision without evidence is rejected.
- A TA can change an unqueued counted finding, and a later decision starts from the previous final
  verdict.
- A reason above 2000 characters, more than 20 evidence lines or an evidence text above 2000
  characters is rejected with 400 (`ReviewDecisionSizeContractTest`), as is a body that is not
  readable JSON (`MalformedBodyContractTest`).
- A review event records the TA, time, old verdict, new verdict and reason and is append-only.
- A student and a TA from another class cannot review or publish.
- Publish fails before the deadline and while one queued pair is undecided.
- Publish succeeds atomically, is idempotent and exposes only final deductions to each student.

## Changelog

| Version | Change |
| --- | --- |
| 1.0.0 | PA#04 human review gate, pass sampling and Publish. |
| 1.1.0 | T133 allows TA decisions on every counted finding and uses the latest decision for final scoring, while queue membership still controls the mandatory Publish gate. |
| 1.1.1 | Small patch: size limits on `reason` and `evidence`, and no control characters in them (400). No change to any other rule. |
| 1.1.2 | Documents the separate post-Publish appeal correction without changing the pre-Publish review gate (T106). |
