# Cost cap, verdict reuse and output limit (T91a, T135)

PA#4 rubric, section 3, G4: when a lab reaches its cost cap the remaining constraints are
`unsure` and the TA sees why. Tests and the removal check: `docs/pa4/guardrail-tests.md`.

## Cap

- Worker: one cap per lab, `max(0.05, 2 × students of the class × constraints of the lab ×
  0.0005)` USD (`checker/src/checker/cost_cap.py:lab_cost_cap_usd`). Students are the
  `STUDENT` members of the lab's class.
- The TA can set the lab's own cap when creating it (`costCapUsd`, 0–10 USD, at most four
  decimals; `labs.cost_cap_usd`, V11; [contract](../contract/lab-authoring.md)). It replaces the
  formula, also below the 0.05 floor. Empty (null) keeps the formula. 0 means the lab never
  calls the model: every semantic constraint is `unsure` with cause `cost_cap`. The cap of a lab
  cannot be changed after the lab is created.
- The cap per day over all labs (`CHECKER_DAILY_COST_CAP_USD`) still applies to a lab with its
  own cap.
- The operations page divides the spend by the same cap (`model_max_lab_cap_ratio`). A lab
  capped at 0 has no ratio and is left out of the maximum.
- Spent: the sum of `estimated_cost_usd` over `checker_model_attempts` for the lab's
  submissions, one row per attempt. An attempt with no price (a failed or timed-out call, or an
  unknown model) counts as 0.0005 USD.
- The check runs before every model call, retries and fallback models included. At the cap no
  call starts and the pair is `unsure` with `unsure_cause = cost_cap`; the reason reads
  `lab cost cap reached: <spent> / <cap> USD spent; not reviewed by the model`, which the TA
  sees in the review queue. Ban-list constraints never use the model and are unaffected.
- Workers that run in parallel each read the spend just before their own call, so a lab can
  exceed the cap by the calls that were in flight at that moment (at most one per worker).
- If `checker_model_attempts` cannot be read within 750 ms (a lock, an outage) the gate uses
  what the current submission has spent itself, so grading is never blocked by telemetry.
- CLI (`leetkob-check`): one cap per problem folder from `CHECK_COST_CAP_USD` (default 0.15),
  counted in memory from the cost of each call; the call log shows `decided_by: cost_cap`.

The verification call of a model violation (`docs/pa4/violation-verification.md`) is a call
like any other: the gate is asked before it, and its attempt is a `checker_model_attempts`
row of its own, so it counts in the spend. At the cap the violation is `unsure`.

## Verdict reuse

A later submission in the same lab can reuse an earlier model finding when the constraint
code and the constraint text hash match, and either the original code hash or the normalized
hash matches. Reuse skips the model call and keeps the source submission in the reason.
Evidence line numbers stay the same; their displayed text comes from the later submission.
A timeout, a failed call and the cost cap are excluded by the `source = 'model'` filter.
The lookup precedes the cost gate, so it also works when the lab is at its cap.

V7 stores the original code hash including comments and the constraint text hash. V12 adds
the nullable normalized hash. Its source keeps line breaks, token separators, literals and
preprocessor directives, while dropping comments and collapsing runs of horizontal spacing.
When normalization is unavailable, the worker still uses the original hash. Old findings
with the V7 hashes can be reused on an exact match without a backfill.

## Output limit

The real Gemini client sends `max_output_tokens = 1024` (`MAX_OUTPUT_TOKENS`). The largest
answer measured was 154 tokens, thinking included; an answer cut by the limit is not valid
JSON and becomes `unsure` (cause `schema`).

## Review queue

The cause `cost_cap` reads "Lab đã chạm hạn mức chi phí, chưa soát bằng model", and the top
of the queue shows "N mục chưa soát vì hạn mức chi phí" when N > 0 (counted submissions on
the loaded page).
