# Contract: published grade adjustments (T107)

Version 1.1.0. A class TA can correct a published counted submission's score.
This is independent of the terminal [appeal](appeals.md) decision: a rejected
appeal is never reopened to correct a grade.

## Endpoints

- `GET /labs/{labId}/grades`: list counted submissions, effective scores and
  adjustment histories, ordered by student UUID then submission UUID.
- `POST /labs/{labId}/submissions/{submissionId}/grade-adjustments`: append a
  correction. Body: `{"score":8.5,"reason":"Manual correction after review"}`.
  Returns 200 with that submission's grade and history, newest first.

A grade is `{submissionId, studentId, score, adjustments}`. Each adjustment has
`id` (increasing integer), `previousScore`, `score`, `reviewerId`, `reviewerName`,
`reason` and `adjustedAt` (RFC 3339 UTC). `reviewerName` (1.1.0) is the current
`users.display_name` of `reviewerId`, null when that account has none. Repeating a request is another explicit correction
and appends another audit event, including when the score stays the same.

Validation order: authentication and persisted role (401), required TA role
(403 `forbidden-role`), canonical UUID parsing (400 `invalid-request`), current
class TA lookup (404 `lab-not-found`), Publish (409 `lab-not-published`), counted
submission lookup for writes (404 `submission-not-found`), body validation (400).
Non-counted, another lab's and absent submissions all return the same 404.
Every successful response uses `Cache-Control: no-store`.

The new score is required, between 0 and 10 inclusive, with at most two decimal
places (insignificant trailing zeroes allowed). The reason is required, trimmed,
nonblank, at most 2000 characters before trimming and contains no control
character except tab, LF or CR. No rounding of invalid precision is allowed.

## Grade and audit rules

The latest adjustment overrides the computed grade in both student APIs
(`GET /student/labs` and `GET /labs/{labId}/submissions/{submissionId}`). A score
of zero is a valid explicit correction. Without an adjustment, the original
AC/non-AC score rule and accepted-appeal exclusions still apply.

The student's published counted submission result additionally includes
`gradeAdjustment: {score, reason, adjustedAt}` for the latest correction, omitted
before Publish or when no adjustment exists. Students never see other students'
corrections or the TA's audit history.

Later appeal decisions change the effective deduction list but preserve the
explicit score correction; a TA may append another correction. The TA page
states this rule before submission. This prevents an unrelated appeal resolution
from silently replacing a deliberate manual grade.

The lab row lock serializes corrections with appeal decisions. The event stores
the effective previous score under that lock. Database triggers reject updates
and deletes. Findings, original reviews, appeal resolutions and Publish timestamps
remain unchanged. There is no delete/undo endpoint; correcting an error requires
another event with a reason.

Required tests cover both student score paths, zero and fractional scores,
precision/range/reason validation, publication, wrong role/class/submission,
malformed IDs, append-only audit and preservation of terminal appeals.
