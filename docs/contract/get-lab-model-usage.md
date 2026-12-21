# Model use of one lab

Status: 1.0.0 (T102, PA#5 load test).

## GET /labs/{labId}/model-usage

Read-only. Behind nginx the path is `/api/labs/{labId}/model-usage`. Returns how many of the lab's
submissions reached the model and what the stored model calls cost, from the rows the checker
already writes (`model_calls`, `checker_model_attempts`). Nothing is computed from prices here, and
nothing is written. The response has `Cache-Control: no-store`.

Access is the same as the review queue ([get-review-queue.md](get-review-queue.md)):

| Caller | Status | Problem type |
| --- | --- | --- |
| TA of the lab's class | 200 | |
| TA of another class, or the lab does not exist | 404 | `urn:leetkob:problem:lab-not-found` |
| Student or admin | 403 | `urn:leetkob:problem:forbidden-role` |
| No token, unknown user, or a role that changed | 401 | `urn:leetkob:problem:unauthenticated` |
| `labId` is not a UUID | 400 | `urn:leetkob:problem:invalid-request` |

| Field | Meaning |
| --- | --- |
| `labId` | The lab, as a lower-case UUID. |
| `submissions` | All submissions stored for the lab, counted or not. |
| `submissionsSentToModel` | Submissions with at least one row in `model_calls`. |
| `modelCalls` | Rows in `model_calls` for the lab: one per constraint the model judged, after retries and the confirming second call. |
| `modelCallCostUsd` | Sum of `model_calls.cost_usd` (USD). A call whose price is unknown counts 0. |
| `modelAttempts` | Rows in `checker_model_attempts` for the lab: every request sent to the provider, including retries, fallback models and confirmation calls. |
| `modelAttemptsWithoutPrice` | Attempts stored without an estimated cost (model not in the price table). |
| `modelAttemptCostUsd` | Sum of `checker_model_attempts.estimated_cost_usd` (USD) over priced attempts. The per-lab cost cap (G4) reads the same rows and counts an unpriced attempt as USD 0.0005. |

```json
{
  "labId": "3f2b1c9e-8a7d-4e6f-9b0a-1c2d3e4f5a6b",
  "submissions": 80,
  "submissionsSentToModel": 80,
  "modelCalls": 80,
  "modelCallCostUsd": 0.0312,
  "modelAttempts": 96,
  "modelAttemptsWithoutPrice": 0,
  "modelAttemptCostUsd": 0.0371
}
```

The attempt cost is the closer figure for "what the provider charged": it includes the confirming
call and retries. The load test (`load/run.mjs`) reports both.

## Changelog

- 1.0.0: first version.

Tests: `backend/src/test/java/com/leetkob/backend/review/LabModelUsageContractTest.java`
(lab-scoped counts and both costs, zeros for a lab without model calls, access rules).
