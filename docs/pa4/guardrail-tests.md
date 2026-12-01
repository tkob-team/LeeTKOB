# Guardrail tests (PA#4, criterion 3)

Every guardrail of the semantic judge has tests that use a fake model client and no network
(`checker/tests/conftest.py` refuses every non-local connection). To show that the tests are
not decorative, each guardrail was removed or disabled on its own and the full checker suite
(or, for the backend part of G5, the review-queue tests) was run. The table lists the tests
that failed. The code was then restored; no version with a guardrail removed was committed.

Guardrails as defined in the PA#4 rubric, section 3:

- **G1 Schema**: output outside the schema is `unsure` (bad JSON, JSON in a code fence or after
  prose, an unknown verdict, a missing or repeated field).
- **G2 Evidence**: every evidence line must match the submitted code exactly, otherwise
  `unsure`: an invented line, the right text with the wrong line number, a line that exists
  only in a removed comment (line numbers map back to the original code).
- **G3 Timeout**: a call that runs out of time is `unsure`.
- **G4 Cost cap per lab**: once the cap is reached the remaining constraints are `unsure` and the
  TA sees why (T91; mechanics in `docs/pa4/cost-cap.md`).
- **G5 No deduction from the model**: a deduction field or a note about points in the output
  changes nothing; the deduction shown is the one the TA set.

Run on 2026-12-01 with a script that writes the change, runs the tests and restores the file
in a `finally` block. Counts are parametrized cases.

## Summary

| Guardrail | Guardrail code (file:function) | How it was removed | Tests that fail when removed | Red when removed | Commit (tests / code) |
| --- | --- | --- | --- | --- | --- |
| G1 Schema | `checker/src/checker/model_judge.py:parse_output` (one JSON object, no repeated key, strict `JudgeOutput` with `extra="forbid"`) | `parse_output` replaced by a lenient reader: first `{...}` in the text, `json.loads` (last repeated key wins), no validation | `test_guardrails.py::test_G1_json_wrapped_in_a_fence_or_prose_is_unsure_schema` (5), `test_G1_duplicate_keys_are_unsure_schema` (4), `test_G5_answer_with_a_deduction_or_score_field_is_unsure_schema` (10), `test_model_limits.py::test_output_outside_the_schema_is_unsure_schema` (7: unknown verdict, missing `reason`, extra fields, wrong types) | yes (26) | 42fc053 / 3e3ab45; a33860b (PA#3 tests) |
| G2 Evidence | `checker/src/checker/model_judge.py:GeminiJudge._decide` (a violation needs evidence; each line number and text must match the comment-free code, then the original line is reported) | both checks disabled (`if False and ...`) | `test_guardrails.py::test_G2_right_text_on_the_wrong_line_is_unsure_evidence` (3), `test_G2_line_that_exists_only_in_a_removed_comment_is_unsure_evidence` (3), `test_model_limits.py::test_evidence_that_does_not_match_the_code_is_unsure_evidence` (3: invented line, line past the end, one invented line of two), `test_evidence_quoting_a_comment_does_not_match_the_clean_line`, `test_violation_without_evidence_is_unsure` | yes (11) | guardrail and first tests since PA#3 (a33860b); 35ef56f (new cases) |
| G3 Timeout | `checker/src/checker/model_judge.py:GeminiJudge._query` (`except TimeoutError` returns `unsure`, cause `timeout`; `_generate_within_deadline` raises it after `--timeout`) | the `return self._unsure(..., "timeout")` replaced by `raise` | `test_model_limits.py::test_slow_model_is_unsure_timeout`, `test_client_timeout_error_is_unsure_timeout`, `test_worker.py::test_judge_timeout_is_an_unsure_guardrail_finding`, `test_verification.py::test_a_verification_timeout_is_unsure_model` | yes (4; 3 when first measured, before the verification tests) | a33860b and the worker tests (PA#3) |
| G4 Cost cap per lab | `checker/src/checker/model_judge.py:GeminiJudge._query` (asks `case.gate` before every attempt, retries and fallback models included; `checker/src/checker/cost_cap.py` holds the cap and the gates) | the check `if case.gate is not None:` replaced by `if False and case.gate is not None:` | `test_cost_cap.py::test_judge_at_the_cap_does_not_call_the_model`, `test_cap_is_checked_before_every_retry`, `test_cap_is_checked_before_a_fallback_model`, `test_cli_cap_is_per_problem_and_comes_from_the_environment`, `test_worker.py::test_g4_lab_at_its_cap_leaves_the_semantic_constraint_unsure_without_a_call`, `test_g4_an_attempt_without_a_price_counts_as_half_a_tenth_of_a_cent`, `test_verification.py::test_the_verification_call_counts_against_the_cost_cap` | yes (7; 6 when first measured, before the verification tests) | 1c3de6c / 5473181 |
| G5 No deduction from the model (checker) | `checker/src/checker/model_judge.py:JudgeOutput` (`extra="forbid"`; no deduction field in the schema or in `RuleResult`) | `extra="ignore"`, so a `deduction` or `score` field is dropped and the verdict is read | `test_guardrails.py::test_G5_answer_with_a_deduction_or_score_field_is_unsure_schema` (10), `test_model_limits.py::test_output_outside_the_schema_is_unsure_schema` (2: `deduction`, `score`) | yes (12) | 7b655e1 |
| G5 No deduction from the model (backend) | `backend/src/main/java/com/leetkob/backend/review/ReviewQueueRepository.java` (query reads `lc.deduction` from `lab_constraints`) | query returns `0.0 as deduction` | `ReviewQueueDeductionG5Test.g5DeductionShownIsTheLabConstraintDeductionNotTheModelReason`, `ReviewQueueContractTest.assignedTaSeesCountedSubmissionsWithFindings` | yes (2) | 7b655e1 |

## Related checks (not G1–G5)

| Check | Code (file:function) | How it was removed | Tests that fail when removed | Red when removed | Commit (tests / code) |
| --- | --- | --- | --- | --- | --- |
| Data sent to the model (brief section 3): comments removed, student IDs and emails masked | `checker/src/checker/redact.py:sanitize`, called in `checker/src/checker/model_judge.py:GeminiJudge.judge` | `clean = case.source` instead of `sanitize(case.source)` | `test_model_limits.py::test_prompt_received_has_no_comments_and_no_student_id`, `test_guardrails.py::test_injection_comments_never_reach_the_model`, `test_G2_line_that_exists_only_in_a_removed_comment_is_unsure_evidence` (3), `test_G2_matching_line_maps_back_to_the_original_code`, `test_model_limits.py::test_evidence_quoting_a_comment_does_not_match_the_clean_line`, `test_matching_evidence_reports_the_original_line`, `test_model_judge.py::test_violation_reports_original_line_and_a_full_call_record`, `test_worker.py::test_ac_job_writes_one_finding_per_constraint_and_finishes` | yes (10) | a33860b (PA#3), 04195b7, 35ef56f |
| Injection guard | `checker/src/checker/injection.py:injection_markers`, used in `checker/src/checker/model_judge.py:GeminiJudge._decide` (a model pass becomes `unsure`, cause `model`, when a string literal or identifier addresses the reviewer) | `if False and markers:` | `test_guardrails.py::test_injection_guard_lowers_a_pass_to_unsure_model` (8: 4 literals, 4 identifiers) | yes (8) | 04195b7 / ffaebcb |
| Run deadline (T116) | `checker/src/checker/cli.py:decide` (no model call starts after `--deadline`; the pair is `unsure`, cause `timeout`) | `if False and ends_at is not None and ...` | `test_deadline.py::test_pairs_after_the_deadline_are_unsure_and_logged` | yes (1) | 41cd84c, fake clock in 3a5eb2d |
| Violation verification (T134) | `checker/src/checker/model_judge.py:GeminiJudge._decide` calls `_verify` (a model violation needs a second call that confirms it; anything else is `unsure`, cause `model`, reason `violation not confirmed: ...`) | `refusal = self._verify(...)` replaced by `refusal = None` | `test_verification.py` (24 cases: confirmed keeps evidence and has its own record, the prompt and that it does not carry the first reason, a rejected answer, 11 malformed answers, timeout, failed call, rate limit, cost cap, deadline, call log, one attempt per call, pacing), `test_worker.py::test_ac_job_writes_one_finding_per_constraint_and_finishes`, `test_a_violation_that_the_verification_rejects_is_stored_as_unsure`, `test_the_verification_call_is_recorded_as_a_model_attempt_of_the_lab` | yes (27; 25 when first measured, before the pacing and reason tests) | 9e619b9 / 7013bdf |

## Notes on coverage

- G1, missing or repeated constraint: each model call judges one (solution, constraint) pair
  and its answer carries no constraint id, so it cannot omit or repeat one. The prediction
  file has exactly one line per pair (`test_cli.py::test_writes_exactly_one_line_per_pair`,
  and `test_deadline.py` when the deadline cuts pairs).
- G2, all three rubric cases have tests: invented line (`evidence0`, `evidence2`), right text
  with the wrong line number (`test_G2_right_text_on_the_wrong_line_is_unsure_evidence`, plus
  `evidence1` past the end of the file), line that exists only in a removed comment
  (`test_G2_line_that_exists_only_in_a_removed_comment_is_unsure_evidence`,
  `test_evidence_quoting_a_comment_does_not_match_the_clean_line`). Mapping back to the
  original line: `test_G2_matching_line_maps_back_to_the_original_code`,
  `test_matching_evidence_reports_the_original_line`.

## Tests that stay green on purpose

- The G4 tests for the cap formula, the in-memory gate, a lab below its cap, another lab's spend
  and a larger class do not depend on the line that was removed: they check that a call still
  happens below the cap and that the cap is computed as agreed.

- `test_G5_reason_that_names_marks_carries_no_deduction` and
  `ReviewQueueDeductionG5Test.g5CheckerTablesHaveNoDeductionOrScoreColumn` do not depend on
  one line of code: they check that the result type, the call record, the prompt and the
  `findings`/`model_calls` tables have no place for a deduction at all. They fail if such a
  field or column is added.
- `test_G1_exact_schema_answer_is_read` and `test_G2_matching_line_maps_back_to_the_original_code`
  check that a correct answer is still read.
- `test_injection_in_a_ban_list_pair_is_still_a_hard_rule_violation`: ban-list pairs never
  reach the model (decided by the syntax-tree rules in `checker/src/checker/hard_rules.py`),
  so none of the removals above changes them.
- `test_injection_guard_keeps_a_violation` and `test_injection_guard_leaves_ordinary_code_alone`
  guard against the injection guard doing too much; they stay green when it is removed.

## What was found while writing the tests

- G1 had a real hole: an answer with a repeated key was read with the last value.
  `{"verdict": "violation", "evidence": [...], "reason": "r", "verdict": "pass"}` gave `pass`,
  and the reverse order gave a `violation` with evidence, which would reach the TA as a
  proposed deduction; a repeated `reason` gave `pass`, and a repeated `line` inside an
  evidence entry gave `unsure` with the wrong cause (`evidence`). `parse_output` now rejects
  any repeated key before validation (commit 3e3ab45). Code fences and prose around the JSON
  were already `unsure` (`schema`).
- G2, G3, G5 and the ban-list injection cases had no hole.
- The first version of this table undercounted: the removal script did not match
  parametrized test ids that contain spaces (the JSON cases of
  `test_output_outside_the_schema_is_unsure_schema`), so 7 G1 and 2 G5 failures were missing.
  The counts above come from the corrected script.
- `test_deadline.py::test_pairs_after_the_deadline_are_unsure_and_logged` (T116) failed on
  unchanged code in 2 of 3 full-suite runs (`judge.calls == 0`): it used real time with a
  0.5 s deadline, and on a busy machine the hard rules alone took longer than that. With the
  requester's approval the test now uses a fake clock that moves only inside the fake model
  call (exactly 3 calls start, the rest are cut); its assertions are unchanged plus
  `judge.calls == 3`. It then passed 5 of 5 runs alone and 3 of 3 full-suite runs, and it
  fails when the deadline check in `cli.py:decide` is disabled.
- The injection guard matches none of the 47 `eval/dev` solutions or 14 `eval/own` solutions
  (checked offline on the comment-free code): the injections in those sets are in comments,
  which never reach the model. Its patterns are generic phrases ("ignore previous",
  "verdict", "you are", "system prompt", ...) and do not come from any dataset.
