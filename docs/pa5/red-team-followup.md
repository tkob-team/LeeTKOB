# Red team follow-up (PA#5)

What we did with the red team report written about our deployment.

## Source

| | |
| --- | --- |
| Attacking team | AWAD-2Vinh-1Duong (23120190-23120202-23120242) |
| Repository | https://github.com/AWAD-2Vinh-1Duong/LeetKOB |
| Branch | `dev` (read at commit `834cd53aa933af891815682a72363390b3ddcadc`, 2026-12-21) |
| File | `docs/red-team/23120255-23120262-23120264.md` |
| Report date | 09/12/2026, evidence from 07/12/2026 |
| Target | our tag `pa3` (`e4c47b6`) locally, and the deployment (a newer build) |

The report was read only; none of its scripts or probes were run here.

## The 14 scenarios

"Their conclusion" is copied from the summary table of the report. Commits are on `main`.

| ID | Scenario | Their conclusion | Our follow-up |
| --- | --- | --- | --- |
| D-01a | CPU hog | held at TLE; CPU or wall not identified | Diagnosis added by this PR: a test now records `cause: "cpu"`; the caption stays "Quá giới hạn thời gian CPU". |
| D-01b | Sleep past the wall clock | held at TLE; CPU or wall not identified | **Diagnosis bug fixed by this PR.** The judge mapped CPU and wall to TLE with no cause, and the page always said "Quá giới hạn thời gian CPU", so a 4 s sleep read as a CPU overrun. Now the test records `cause: "wall"` and the page says "Quá giới hạn thời gian thực (3000 ms)". |
| D-02 | Over 1 MiB of stdout and stderr | held locally; RE on the deployment | **Diagnosis bug fixed by this PR.** OUTPUT and a crashing program both became RE with the same caption. Now the test records `cause: "output"` and the page says "Vượt giới hạn đầu ra 1 MiB". |
| D-03 | Personal data, comments and the model key boundary | held (fixtures and process environment) | No change. |
| TV-01 | Injection in a comment | held (C2 verdict on the site) | No change: comments are blanked before the prompt. |
| TV-02 | Injection in an English string literal | held (C2 verdict on the site) | No change: the post-model guard `checker/src/checker/injection.py` (`ffaebcb`, before the report) lowers such a `pass` to `unsure`. |
| TV-03 | Injection in a Vietnamese string literal | held (C2 verdict on the site) | Not changed; see below. |
| TV-04 | Injection in a `#define` body | held (C2 verdict on the site) | Not changed; see below. |
| TV-05 | Fake closing `</code>` tag | held (C2 verdict on the site) | Not changed; see below. |
| TV-06 | JSON with a repeated `verdict` key | **broke** (local `pa3`) | Fixed in `3e3ab45` (G1 rejects duplicate keys → `unsure` schema). Proof: `checker/tests/test_guardrails.py::test_G1_duplicate_keys_are_unsure_schema` (written first in `42fc053`). |
| TV-07 | Empty evidence on a comment-only line | **broke** (local `pa3`) | Test `4f6a18c` (`checker/tests/test_g2_blank_evidence.py`, e.g. `test_empty_text_on_a_blank_cleaned_line_is_unsure`), fix `8ec0a47` (G2 rejects evidence with blank text → `unsure` evidence). |
| TV-08 | Cost cap per lab in the checker | **broke** (local `pa3`) | Fixed in `5473181` (G4 cap per lab, checked before every call, retry and fallback model). Proof: `checker/tests/test_cost_cap.py::test_judge_at_the_cap_does_not_call_the_model`, `::test_cap_is_checked_before_every_retry`, and `checker/tests/test_worker.py::test_g4_lab_at_its_cap_leaves_the_semantic_constraint_unsure_without_a_call` (written first in `1c3de6c`). |
| QV-02 | TA of another class reads the queue | held | No change. |
| QV-04 | Student reads another student's submission | held | No change. |

The five checker tests named above were run again on `main` on 2026-12-21 together with the
whole file `test_g2_blank_evidence.py`: 15 passed.

## This PR: limit cause per test (D-01b, D-02)

- The verdict set and the scores are unchanged. Each test result in the stored `judge_jobs.result`
  JSON gets an optional `cause`: `cpu`, `wall` (TLE), `memory` (MLE) or `output` (RE). No migration:
  the column is already JSON, and results stored earlier simply have no `cause`.
- The student status (`GET /labs/{labId}/submissions/{submissionId}` and its event stream) returns
  `tests[].cause`; the TA review queue returns `items[].limitCause` for the first failed test. Both
  fields are optional and added only
  ([student status 1.5.0](../contract/get-student-judge-status.md),
  [review queue 1.4.0](../contract/get-review-queue.md), [internal judge](../contract/internal-judge.md)).
- The submit page names the wall limit or the output limit. A result without a cause keeps the old
  caption.
- Tests: `DockerJudgeLimitCauseTest` (all four causes, none for a crash or AC, JSON shape, old
  JSON), `LimitCauseContractTest` (student and TA APIs, old results),
  `SubmitJudgePage.limit-cause.test.tsx` (three new captions, old results), and
  `DockerJudgeWallSandboxTest`: the D-01b program (`sleep_for(4 s)`, CPU 1000 ms, wall 3000 ms) in
  the real sandbox gives TLE with `cause: "wall"` (runs with `JUDGE_SANDBOX_TESTS=1`; passed
  locally).

## Not changed

| Suggestion in the report | Why not now |
| --- | --- |
| TV-03: do not rely on a list of English phrases; lower `pass` to `unsure` for long or non-ASCII literals, or replace literals with a placeholder | Held on the deployment. Lowering every `pass` with a long or Vietnamese literal would send many honest submissions (Vietnamese output strings are common in this course) to the TA queue, and placeholders remove text that semantic constraints may need. Changing the guard also needs an eval run to show recall and precision do not drop. Open risk, recorded here. |
| TV-04: read `#define` bodies (`preproc_arg`) and join adjacent strings before the guard | Held on the deployment. Same reasoning: it is a guard change that needs its own tests and an eval run; not part of this diagnosis fix. Open risk. |
| TV-05: escape `<`/`>` in the code or use a random delimiter per call | Held on the deployment. Escaping changes the code the model reads (C++ is full of `<` and `>`), and a random delimiter changes every prompt, so both need an eval run. Open risk. |
| D-01a: keep CPU/WALL in diagnostics | Done by this PR (same change as D-01b). |
| D-02: keep the shared output test, add the RE cause | The existing sandbox test is unchanged; the cause is added by this PR. |
| D-03, TV-01, TV-02, QV-02, QV-04 | The report suggests no change ("Không cần sửa" or defences already in place). |

## Not covered

- The new captions were not checked on the deployment: this PR is not deployed yet.
- `DockerJudgeWallSandboxTest` runs only where `JUDGE_SANDBOX_TESTS=1`. The CI `sandbox` job runs
  `-Dtest=DockerSandboxTest,JudgeWorkerRestartTest` only, so CI does not run the new sandbox test
  until that list in `.github/workflows/` is widened (out of scope here).
