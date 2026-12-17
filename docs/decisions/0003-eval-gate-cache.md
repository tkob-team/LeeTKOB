# ADR 0003: Remember a passed eval by content hash

Status: accepted (2026-12-17, T146).

The required check `eval` runs the real model when a pull request touches the checker,
the eval or its workflow. Until now every later push to that pull request ran the model
again, even when the push changed only documentation, and spent quota of the Free tier
key to repeat a result. A green pull request run now saves a PASS record, and a later run
with exactly the same content reuses it.

## Decision

The key is `eval-pass-v1-<sha256>` over the Git object hashes, at the checked-out merge
commit, of everything that can change the result: `checker`, `eval/dev`, `eval/own`,
`scripts/ci-eval-gate.sh`, `scripts/eval-cost-summary.mjs`, `scripts/eval-gate-decide.sh`,
`.github/workflows` and `frontend/.nvmrc`. The model name and its settings are in the
workflow, so changing them changes the key.

- Only `pull_request` runs read or write the record, with the exact key and no
  `restore-keys`. The record holds the key, status, run URL, attempt, commit, time and both
  summaries. `eval` prints the reused figures and links the original run.
- No key, a miss, a record that does not validate, or a cache service error means a full run.
- Tags `pa*` and `workflow_dispatch` always run the model and never use the cache.
- The check for the model key still runs first, so a pull request from a fork fails as before.

`scripts/test-eval-gate-cache.sh` tests these rules without a model call, and `eval-decide`
runs it before it decides.

## Alternatives

**Merge queue.** It tests the combined commit just before the merge, which solves a
different problem. Pushes to an open pull request would still repeat the model run, and
each queued merge would add one more. The branch rule that requires an up-to-date branch
already makes the pull request run test the merged content.

**Recording a PASS on `main`.** A push to `main` does not run the model, so a record
written there would claim a result that the run did not produce. Running the model on `main`
just to write one would spend the quota this decision saves.

## Limits

- A PASS means "this exact content passed at least once". Model output varies between runs,
  so it does not mean that the next run would pass. Use `workflow_dispatch` for a fresh
  result; re-running a passed pull request run reuses the record.
- A pull request that changes the workflow or the gate scripts can still weaken the gate,
  with or without the cache. Including them in the key forces a new run but does not judge
  the change, so such a pull request needs a human review.
- GitHub scopes the record to the pull request that wrote it. Another pull request with the
  same content runs the model once itself.
- GitHub evicts unused cache entries. The cost is one more full run.
