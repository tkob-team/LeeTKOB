# Guardrail tests (PA#4, criterion 3)

Every guardrail of the semantic judge has tests that use a fake model client and no network
(`checker/tests/conftest.py` refuses every non-local connection). To show that the tests are
not decorative, each guardrail was removed or disabled on its own and the full checker suite
(or, for the backend part of G5, the review-queue tests) was run. The tables list the tests
that failed. The code was then restored; no version with a guardrail removed was committed.

Guardrail names as used in this repository: G1 output schema, G2 evidence matches the code,
G3 comments and identities removed before the call, G4 call limits (T91), G5 the model never
sets a deduction.

Run on 2026-12-01 at the commit that adds this file, with a script that writes the change,
runs the tests and restores the file in a `finally` block.

## Summary

| Guardrail | Guardrail code (file:function) | How it was removed | Tests that fail when removed | Red when removed | Commit (tests / code) |
| --- | --- | --- | --- | --- | --- |
| G1 output schema | `checker/src/checker/model_judge.py:parse_output` (strict `JudgeOutput`, one JSON object, no repeated key) | `parse_output` replaced by a lenient reader: first `{...}` in the text, `json.loads` (last repeated key wins), no validation | `test_guardrails.py::test_G1_json_wrapped_in_a_fence_or_prose_is_unsure_schema` (5 cases), `test_G1_duplicate_keys_are_unsure_schema` (4), `test_G5_answer_with_a_deduction_or_score_field_is_unsure_schema` (10) | yes (19 cases) | 42fc053 / 3e3ab45 |
| G2 evidence matches the code | `checker/src/checker/model_judge.py:GeminiJudge._decide` (violation needs evidence; each line number and text must match the comment-free code) | both checks disabled (`if False and ...`) | `test_model_limits.py::test_evidence_that_does_not_match_the_code_is_unsure_evidence` (3 cases), `test_evidence_quoting_a_comment_does_not_match_the_clean_line`, `test_violation_without_evidence_is_unsure` | yes (5 cases) | a33860b (existing tests) |
| G3 comments and identities removed | `checker/src/checker/redact.py:sanitize`, called in `checker/src/checker/model_judge.py:GeminiJudge.judge` | `clean = case.source` instead of `sanitize(case.source)` | `test_model_limits.py::test_prompt_received_has_no_comments_and_no_student_id`, `test_guardrails.py::test_injection_comments_never_reach_the_model`, `test_model_limits.py::test_evidence_quoting_a_comment_does_not_match_the_clean_line`, `test_matching_evidence_reports_the_original_line`, `test_model_judge.py::test_violation_reports_original_line_and_a_full_call_record`, `test_worker.py::test_ac_job_writes_one_finding_per_constraint_and_finishes` | yes (6) | a33860b, 04195b7 (existing and new tests) |
| G4 call limits | | | | | T91 |
| G5 model never sets a deduction (checker) | `checker/src/checker/model_judge.py:JudgeOutput` (`extra="forbid"`; no deduction field in the schema or in `RuleResult`) | `extra="ignore"`, so a `deduction` or `score` field is dropped and the verdict is read | `test_guardrails.py::test_G5_answer_with_a_deduction_or_score_field_is_unsure_schema` (10 cases) | yes (10) | 7b655e1 |
| G5 model never sets a deduction (backend) | `backend/src/main/java/com/leetkob/backend/review/ReviewQueueRepository.java` (query reads `lc.deduction` from `lab_constraints`) | query returns `0.0 as deduction` | `ReviewQueueDeductionG5Test.g5DeductionShownIsTheLabConstraintDeductionNotTheModelReason`, `ReviewQueueContractTest.assignedTaSeesCountedSubmissionsWithFindings` | yes (2) | 7b655e1 |
| Deadline (T116) | `checker/src/checker/cli.py:decide` (no model call starts after `--deadline`; the pair is `unsure`, cause `timeout`) | `if False and ends_at is not None and ...` | `test_deadline.py::test_pairs_after_the_deadline_are_unsure_and_logged` | yes (1) | 41cd84c, fake clock in 3a5eb2d |
| Injection guard | `checker/src/checker/injection.py:injection_markers`, used in `checker/src/checker/model_judge.py:GeminiJudge._decide` (a model pass becomes `unsure`, cause `model`, when a string literal or identifier addresses the reviewer) | `if False and markers:` | `test_guardrails.py::test_injection_guard_lowers_a_pass_to_unsure_model` (8 cases: 4 literals, 4 identifiers) | yes (8) | 04195b7 / ffaebcb |

## Tests that stay green on purpose

- `test_G5_reason_that_names_marks_carries_no_deduction` and
  `ReviewQueueDeductionG5Test.g5CheckerTablesHaveNoDeductionOrScoreColumn` do not depend on
  one line of code: they check that the result type, the call record, the prompt and the
  `findings`/`model_calls` tables have no place for a deduction at all. They fail if such a
  field or column is added.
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
- G5 and the ban-list injection cases had no hole.
- `test_deadline.py::test_pairs_after_the_deadline_are_unsure_and_logged` (T116) also failed
  in the first G1 and injection runs, and on unchanged code in 2 of 3 full-suite runs
  (`judge.calls == 0`): it used real time with a 0.5 s deadline, and on a busy machine the
  hard rules alone took longer than that. With the requester's approval the test now uses a
  fake clock that moves only inside the fake model call (exactly 3 calls start, the rest are
  cut); its assertions are unchanged plus `judge.calls == 3`. It then passed 5 of 5 runs alone
  and 3 of 3 full-suite runs, and it fails when the deadline check in `cli.py:decide` is
  disabled (row "Deadline" above). The flaky failures are not counted in the G1 and injection
  rows.
- The injection guard matches none of the 47 `eval/dev` solutions or 14 `eval/own` solutions
  (checked offline on the comment-free code): the injections in those sets are in comments,
  which never reach the model. Its patterns are generic phrases ("ignore previous",
  "verdict", "you are", "system prompt", ...) and do not come from any dataset.
