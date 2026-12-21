# T106 implementation brief

Recorded before implementation on 2026-12-21 (Asia/Ho_Chi_Minh).

## Request

Implement tracker T106 end to end. A student may appeal an individual published
deduction within seven days of publication. The class TA accepts or rejects it
with a reason. A resolved appeal cannot be reopened. Reject requests before
Publish (A1), protect another student's submission (A2), and retain actor,
timestamp and reason for creation and resolution (A3).

## Design

- Add a new migration, preserving all existing migrations. Use one unique appeal
  per submission and constraint and append-only resolution events. No changes to
  existing tests, dependencies, eval data or labels.
- Serialize writes on the lab row, as review/Publish already do. Check the
  current persisted role and class membership, counted submission, publication,
  deadline and final violation before accepting a request.
- Separate student read/create routes from the class TA list/resolve routes.
  Both use `Cache-Control: no-store`. Return explicit RFC 9457 problem types.
- Acceptance removes only the disputed deduction, in the same transaction as
  the resolution audit. Rejection keeps it. Original checker and review events
  remain intact. Both student score interfaces use the same effective outcome.
- Extend the existing published result with a Vietnamese per-deduction form and
  resolution history; add a TA appeal page linked from the review queue.

## Verification

Add contract tests for pre-publication refusal, ownership/class/role boundaries,
seven-day boundary, malformed/missing IDs, duplicate/concurrent requests,
terminal resolutions, score updates and immutable audit. Add UI tests for create,
resolve, failure and disabled states. Run the four root `make` gates with JDK 25.
Use fake accounts and model responses only. Deployed checks require a merged
build and a separately recorded timestamp, commands and observed results.
