# Violation verification (T134)

A violation proposed by the model is a proposed deduction, so a wrong one costs a student
points. The model is not deterministic even at temperature 0 (the same pair gave violation, pass
and violation in three runs), so a violation is confirmed by a second call before it is kept.

## Flow

1. The first call answers as before (`pass`, `unsure` or `violation`). `pass` and `unsure` are
   final, and a violation whose evidence does not match the code is already `unsure` (cause
   `evidence`); none of these makes a second call.
2. For a violation with matching evidence one verification call is made to the same model. Its
   prompt (`VERIFICATION_TEMPLATE`, general, not written for any dataset) holds the lab
   statement, **one** constraint, the numbered comment-free code and the evidence lines, and
   asks whether those lines, read literally, break exactly this constraint. It never sees the
   first call's reason: a reason can add a requirement that the constraint text does not
   contain, and a verifier that reads it repeats the claim instead of checking it (v4; a
   looser prompt that kept the reason produced a wrongful deduction in every run). It says that the lab's other constraints (such as a ban on library functions)
   are checked separately and do not count here.
3. The answer is JSON `{"confirmed": bool, "reason": str}`, read as strictly as the first
   answer (one object, no repeated key, no extra field, a real boolean).
4. `confirmed: true`: the verdict stays `violation` with the first call's evidence and reason.
   Anything else becomes `unsure` with `unsure_cause = model` and the reason
   `violation not confirmed: <why>`; no new cause and no migration. The cases are a `false`
   answer, an answer outside the schema, a timeout or a failed call, a rate limit that
   survives the retries, the cost cap and the checker deadline.

## Records and limits

- The verification has its own record `call["verification"]` (model, request id, tokens,
  latency, cost, attempts, outcome, confirmed); the record of the first call is unchanged. The
  call log (`--call-log`) carries both.
- Each verification attempt is reported as its own `model_attempt` (own `model_call_id`) and
  stored in `checker_model_attempts`, so it counts in the lab's spend (G4, `cost-cap.md`) and
  is checked against the cap before it starts, like every other attempt.
- With `leetkob-check`, no verification call starts after `--deadline`.
- The real client picks the response schema from the prompt: a prompt that starts with
  `VERIFICATION_MARKER` gets the verification schema.
