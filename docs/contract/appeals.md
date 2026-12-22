# Contract: published deduction appeals (T106)

Version: 1.1.0. Complements `human-gate.md` without reopening the pre-Publish gate.
1.1.0 adds `reviewerName` to each record.

## Access and errors

All routes require authentication (401) and a matching persisted role. A stale
token role is 401. A role not allowed on the route is 403 `forbidden-role`.
Malformed UUIDs are 400 `invalid-request`. A student must still belong to the
lab's class and own its counted submission. A TA must currently teach the lab's
class. Inaccessible/missing labs are 404 `lab-not-found`; inaccessible/missing
submissions are 404 `submission-not-found`. These checks precede publication
and request-field validation. Every successful response is `Cache-Control: no-store`.

## Student routes

`GET /labs/{labId}/submissions/{submissionId}/appeals` returns an array of appeal
records for that student's counted submission. Before Publish it returns 409
`lab-not-published`, exposing no findings. Reading remains allowed after expiry.

`POST /labs/{labId}/submissions/{submissionId}/appeals/{constraintCode}` takes
`{"reason":"Why this deduction is disputed"}` and returns 201 with the record.

- Publish is required; otherwise 409 `lab-not-published` (A1).
- Creation is allowed from `published_at` inclusive until `published_at + 7 days`
  exclusive, using the server's clock. Expiry is 409 `appeal-window-closed`.
  The INSERT checks this window against the same timestamp it stores as
  `createdAt`; a request that crosses the cutoff during validation is refused.
- Only an effective final violation on an AC counted submission can be appealed;
  other pairs are 404 `finding-not-found`.
- At most one appeal exists per pair, including resolved pairs. Repeated creation
  is 409 `appeal-already-exists`; there is no edit/delete/reopen route.
- Reasons are trimmed, nonblank, at most 2000 characters before trimming, with
  no control characters except tab, LF and CR; invalid reasons are 400.

## TA routes

`GET /labs/{labId}/appeals` lists records for that class TA, oldest first, with
submission ID, constraint code/text, original deduction/evidence/review reason
and the appeal/resolution reasons. Before Publish it returns 409 `lab-not-published`.

`POST /labs/{labId}/appeals/{appealId}/resolution` takes
`{"decision":"accept","reason":"The cited call is allowed"}` (or `reject`).
It returns 200 with the resolved record. An inaccessible/missing appeal is 404
`appeal-not-found`. A resolved appeal is 409 `appeal-already-resolved`. Both
decisions require a reason with the same bounds as creation. Resolution may occur
after the seven-day creation window.

Acceptance removes only that deduction from both the student's published result
and lab-list score, recalculating `max(0, 10 - effective deductions)`. Rejection
leaves the score unchanged. Neither modifies checker findings, pre-Publish TA
review events or the immutable publication timestamp. No appeal can increase a
deduction. T107 provides separate explicit [score corrections](grade-adjustments.md).
When one exists, acceptance removes the deduction but preserves the explicit
score. The TA can append another correction; neither action reopens an appeal.

## Record and persistence

Each record contains `id`, `submissionId`, `constraintCode`, `studentId`, `reason`,
`createdAt`, `status` (`pending`, `accepted`, `rejected`), `reviewerId`,
`reviewerName`, `resolutionReason` and `resolvedAt` (the last four null while pending).
`reviewerName` is the current `users.display_name` of `reviewerId`; it is also null when
that account has no display name.
Times are RFC 3339 UTC. Students see only their own records (A2), never another
student's appeals, checker proposals or review history.

Creation and resolution are immutable database events carrying actor, server
time and reason (A3). A unique pair prevents duplicate appeals; a unique
resolution foreign key prevents two outcomes. Transactions lock the lab row,
serializing creation/resolution with Publish and review. The original deduction
and evidence remain available to the TA after acceptance for the audit trail.

Required tests cover role and ownership boundaries, pre-Publish refusal,
expiry, duplicate creation, one terminal resolution, accepted/rejected scores in
both student interfaces, invalid bodies/IDs, immutable events and concurrent
writes. Existing tests and historical migrations are preserved.
