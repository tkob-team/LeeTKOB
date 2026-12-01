# Recall variance of the CI eval gate

Source: artifact `eval-gate` of the first CI run of PR #85 (run 46696302399, key `GEMINI_API_KEY`,
model `gemini-3.5-flash-lite`, `--no-fallback`, `GEMINI_RPM=12`). Counted from its `calls.jsonl`.

| Run | Recall dev | Unsure dev | Rate-limited pairs (first call / verification) | Time dev |
| --- | --- | --- | --- | --- |
| PR #84, CI | 35/37 (94.6%) | 2/102 | not counted | 346 s |
| PR #85, CI | 31/37 (83.8%) | 8/102 | 6 / 3 | 590 s |

## Rate limits in the PR #85 run

- `eval/dev`: 6 pairs ended `unsure` because the first call was still rate limited after 3 retries,
  and 3 more because the verification call was (pair kept `unsure`, "not confirmed: rate limited
  after 3 retries"). 19 records needed more than one attempt.
- `eval/own`: 1 pair ended `unsure` for the same reason; 2 records needed more than one attempt.
- Upper bound of 429 responses: 53 in `eval/dev`, 5 in `eval/own` (every attempt after the first is
  counted as a 429; the call log does not store the HTTP status of each attempt, so a retry after a
  5xx would be counted too). The run took 590 s against 346 s for PR #84.
- None of these was a daily quota error (`quota_exhausted` appears nowhere).

## The 6 violations that were not caught

All six were predicted `unsure`, none was a wrong verdict, and wrongful deductions stayed 0.

| Pair | Why `unsure` |
| --- | --- |
| `sort-merge/s04 C2`, `sort-merge/s07 C2`, `dynamic-array/s04 C2`, `reverse-words/s07 C2` | the model said `violation` or was never answered, and the call or its verification hit the rate limit |
| `binary-search/s04 C2`, `dynamic-array/s05 C2` | the verification call rejected the first call's `violation` (real model variance) |

So four of the six misses come from rate limiting, not from the model's judgement. The recall of
35/37 in the other CI run had no such misses.

## What this does and does not show

- The checker keeps its rule that an unanswered call is `unsure`, never a deduction; that is why
  the failure shows as lower recall and not as wrongful deductions.
- The difference between the two runs is mostly the key's per-minute limit, which was hit in one run.
  Running one model job at a time (concurrency group `eval-model`) removes overlap between two CI
  runs; it does not change the limit of a single run (about 65 first and verification calls plus
  retries in about 6 minutes).
- Not done, because the quota of the PR key allows one run: lowering `GEMINI_RPM` below 12 to stay
  under the limit, or re-running to measure the spread. Both need a decision and a new key's quota.
