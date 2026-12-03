# PA#04 evidence

Team: `23120255-23120262-23120264`. This file lists what a grader needs to check PA#04. Commands are
the ones in the [README](README.md). Where a number comes from a file, the file is named.

## 1. CI run for the pa4 tag

CI runs of the tag `pa4` (workflow CI, push of the tag, full eval with the release key):
<https://github.com/tkob-team/LeeTKOB/actions?query=branch%3Apa4>

## 2. Eval gate

Blocked pull request and the commit that fixed it: pull request
[#89](https://github.com/tkob-team/LeeTKOB/pull/89) (T126). Its first push added three own cases
(`eval/own/solutions/count-distinct/s06`–`s08`, commit `328313c`) that the hard rules of that day
get wrong. The `eval` check of
[run 46772159663](https://github.com/tkob-team/LeeTKOB/actions/runs/46772159663) went red:
`eval/own` recall 80.0% (8/10), target at least 90%, wrongful deductions 0 (`eval/dev` passed at
34/37); GitHub showed the merge state `BLOCKED`. The commits that fixed the checker, not the data:
`2803130` (namespace forwarding and macro expansion in `hard_rules.py`, new `macro_expand.py`;
tests first in `d2486db`) and `965eb01` (HTTP code of a 4xx model error in the call log; test first
in `92e547e`). Green run after the fix: [run 46774138084](https://github.com/tkob-team/LeeTKOB/actions/runs/46774138084) (`eval/dev` recall 34/37, `eval/own` 10/10, wrongful 0 in both; merge state `CLEAN`). Of the three
cases only `s06` and `s07` were red: `s08` (`using std::sort;` never called, label `pass`) was
already a `pass`, so the third weak spot of the T73 note did not reproduce; the case stays as a
guard. Details: [AI-LOG.md](AI-LOG.md), entry T126.

How a pull request from a fork, which has no secrets, is handled: the `eval` job of
[ci.yml](.github/workflows/ci.yml) runs on `pull_request` (never `pull_request_target`), so a
fork's run gets an empty `GEMINI_API_KEY`. [scripts/ci-eval-gate.sh](scripts/ci-eval-gate.sh)
then stops before any model call and fails the job with `eval gate needs GEMINI_API_KEY; PRs from
forks cannot run it`. The job never passes silently; a maintainer re-runs the change from a branch
of this repository. The same message appears if the secret is deleted. The key lives only in the
repository secret `GEMINI_API_KEY` and is set on the one step that needs it.

What the eval gate does: three jobs in [ci.yml](.github/workflows/ci.yml). `eval-decide` decides
whether the model runs and rejects a missing key. `eval-model` installs the checker with
`uv sync --locked`, runs `leetkob-check` with the real model (always `--no-fallback`, `--deadline
900`, model `gemini-3.5-flash-lite`) on `eval/dev` and `eval/own`, and scores each prediction file
with `node eval/dev/eval.mjs`; it fails on any non-zero exit code of the checker or of `eval.mjs`,
uploads predictions, call logs, reports and summaries as the `eval-gate` artifact, and prints model
calls, tokens, estimated cost and time at the end of the log. `eval` is the required check: it
always reports a status, green when the model run was not needed or passed, red when the decision or
the model run failed or was cancelled. There is no `continue-on-error` and no `|| true`. The ruleset
must list `eval` as a required check.

Rules of the gate (in [ci.yml](.github/workflows/ci.yml) and
[scripts/ci-eval-gate.sh](scripts/ci-eval-gate.sh)):

1. **Key by event.** `pull_request` uses the secret `GEMINI_API_KEY`; a push of a tag `pa*` and
   `workflow_dispatch` use `GEMINI_API_KEY_RELEASE`. Each is a key of its own Google project on the
   Free tier (about 500 requests a day per project; one eval run is about 60 requests). The
   workflow fills only the variable of the current event, so a pull request never falls back to
   the release key.
2. **Pull request: model only when it matters.** The trigger has no `paths:` filter, because a
   required check that never starts would block the pull request. A step lists the pull request's
   own changes with `git diff --name-only BASE...HEAD` (three dots: since the merge base, so work
   already merged into `main` does not count). If nothing under `checker/`, `eval/dev/`,
   `eval/own/` (which holds `eval.mjs`) or `.github/workflows/` changed (committed run logs under
   `eval/runs/` do not count), it prints `no checker or eval change, model run skipped`, makes no
   model call, and is green.
3. **Tag `pa*` and `workflow_dispatch`** always run the full eval. **A push to `main`** (a merge)
   never calls the model: it prints `main push: gated in its pull request, model run skipped` and
   is green, because the pull request was gated before the merge.
   **One model run at a time.** `eval-model` is in the concurrency group `eval-model` of the whole
   repository with `cancel-in-progress: false`, so two runs never share a key's per-minute limit;
   a run that skips the model never waits. GitHub keeps one waiting run per group, so a third run
   replaces a waiting one; its `eval` then fails as cancelled and is re-run by hand.
4. **Daily quota exhausted.** If the call log of a run contains an attempt with outcome
   `quota_exhausted`, the job fails with `daily model quota exhausted, rerun after 15:00 VN`
   instead of reporting a low recall as if it were a checker result. There is never a fallback
   model.
5. **Fork or missing key.** A step before any other work fails the job with `eval gate needs
   GEMINI_API_KEY; PRs from forks cannot run it`. This happens even when the skip rule of point 2
   would apply, so a missing key is never hidden (a push to `main` needs no key).

Recall of the first CI run of the main-push fix (PR #85), 83.8% (31/37), and what it says about
variance: [docs/pa4/recall-variance.md](docs/pa4/recall-variance.md).

Three repeated runs in CI, same commit. Commit `76bfce2703573c93106036dc6b8692e16c65b810` (merge
of #89, `main`); started one after the other with `gh workflow run ci.yml --ref main`, each only
after the previous run had finished and no other run was active. They are `workflow_dispatch` runs,
so they used the key `GEMINI_API_KEY_RELEASE`, `--no-fallback`, model `gemini-3.5-flash-lite`. The
`eval` check was green in all three. See the `eval-gate` artifact of each run.

| Run | Commit | `eval/dev` wrongful / recall / unsure | `eval/own` wrongful / recall / unsure | Time dev + own | Model calls | Estimated cost |
| --- | --- | --- | --- | --- | --- | --- |
| [1](https://github.com/tkob-team/LeeTKOB/actions/runs/46776380270) | `76bfce2` | 0 / 36/37 (97.3%) / 2/102 | 0 / 10/10 / 0/17 | 346 s + 37 s | 52 | USD 0.0247 |
| [2](https://github.com/tkob-team/LeeTKOB/actions/runs/46777476826) | `76bfce2` | 0 / 37/37 (100%) / 1/102 | 0 / 10/10 / 0/17 | 347 s + 36 s | 52 | USD 0.0248 |
| [3](https://github.com/tkob-team/LeeTKOB/actions/runs/46778546219) | `76bfce2` | 0 / 37/37 (100%) / 0/102 | 0 / 10/10 / 0/17 | 342 s + 36 s | 52 | USD 0.0246 |

`eval/dev` recall: minimum 36/37 (97.3%), maximum 37/37 (100%). `eval/dev` unsure: minimum 0/102,
maximum 2/102 (2.0%). `eval/own` was identical in the three runs (10/10, unsure 0/17). No run had a
wrongful deduction, a rate-limit, a quota or a client error.

Pairs whose verdict changed between the three runs (all in `eval/dev`):

| Pair | Label | Run 1 | Run 2 | Run 3 |
| --- | --- | --- | --- | --- |
| `dynamic-array/s04 C3` | pass | pass | unsure | pass |
| `dynamic-array/s05 C2` | violation | unsure | violation | violation |
| `reverse-words/s02 C2` | pass | unsure | pass | pass |

Each `unsure` is a first call that said `violation` and a verification call (section 4) that did
not confirm it, so none became a deduction. On the two pairs labelled `pass` that is the
verification doing its job; on `dynamic-array/s05 C2` (labelled `violation`) it cost one catch in
run 1. Three pairs out of 119 changed.

Cost of one CI run, measured from the call logs of these three runs: 52 model calls (47 on
`eval/dev`, 5 on `eval/own`; the other pairs are decided by the hard rules), about 49,200 input and
3,500 output tokens, estimated USD 0.0246 to 0.0248 at paid-tier prices, about 380 s of checker
time. The keys belong to Google projects on the Free tier, so the amount actually paid is USD 0. A
run uses about 60 of the roughly 500 daily requests of a key.

### Local runs of the current checker (not CI)

These are **local runs**, not CI. They were made with `scripts/marking-proxy-check.sh` (the proxy
setup of section 3) and `--no-fallback` (one model), with an untracked `dev2.env` (a key of
another Google project, so the marker's daily quota is not used), one run after the other, on
the checker of pull request #82 (verification call without the first call's reason). Source:
the T134 v4 entry of [AI-LOG.md](AI-LOG.md). The call logs, predictions and reports are in
[eval/runs/2026-12-01-verify-independent/](eval/runs/2026-12-01-verify-independent/).

| Run | Wrongful | Recall | Unsure | Time |
| --- | --- | --- | --- | --- |
| `eval/dev` 1 | 0 | 35/37 | 2/102 | 360 s |
| `eval/dev` 2 | 0 | 36/37 | 2/102 | 366 s |
| `eval/dev` 3 | 0 | 35/37 | 2/102 | 361 s |
| `eval/own` | 0 | 8/8 | 0/14 | 41 s |

Targets of `eval.mjs`: 0 wrongful deductions, recall at least 90%, unsure at most 20%.
Mean recall of the three dev runs is 35.33/37 (95.5%); the minimum is 35/37 (94.6%), the maximum
36/37 (97.3%).

Pairs whose verdict changed between the three runs:

| Pair | Run 1 | Run 2 | Run 3 |
| --- | --- | --- | --- |
| `dynamic-array/s05 C2` | unsure | violation | unsure |
| `dynamic-array/s07 C3` | unsure | violation | violation |
| `reverse-words/s04 C2` | pass | unsure | pass |
| `sort-merge/s06 C2` | violation | unsure | unsure |

In every changed pair the verification call (section 4) rejected a violation in at least one run,
which is why the result is `unsure`. No changed pair ended as a wrongful deduction.
`reverse-words/s04 C2` is labelled `pass`; before the verification call it was a wrongful
deduction in some runs (see the T91a and T134 entries of AI-LOG).

## 3. Held-out run

The command is in the README, section
[Held-out run (marking)](README.md#held-out-run-marking):

```sh
docker build -t leetkob-checker checker
mkdir -p out
docker run --rm --memory 1g --pids-limit 256 --user "$(id -u):$(id -g)" --env-file marking.env \
  -e HTTPS_PROXY=http://<proxy>:<port> \
  -v "$PWD/<held-out>:/data:ro" -v "$PWD/out:/out" \
  leetkob-checker --data /data --out /out/predictions.jsonl --call-log /out/calls.jsonl
```

**Where it was tried.**

- Linux / WSL with Docker Desktop (engine "Docker Desktop", folder on the WSL disk): the command
  above, with `--user "$(id -u):$(id -g)"` (2026-12-02).
- Windows PowerShell with Docker Desktop, folder on `C:`: drop the `--user` line and use
  `"${PWD}\<held-out>:/data:ro"` and `"${PWD}\out:/out"`; tried 2026-12-02 with `MODEL_OFF=1` on
  `eval/own`: 17 predictions, exit 0.
- macOS: not tried.

```powershell
docker build -t leetkob-checker checker
New-Item -ItemType Directory -Force out | Out-Null
docker run --rm --memory 1g --pids-limit 256 --env-file marking.env `
  -e HTTPS_PROXY=http://<proxy>:<port> `
  -v "${PWD}\<held-out>:/data:ro" -v "${PWD}\out:/out" `
  leetkob-checker --data /data --out /out/predictions.jsonl --call-log /out/calls.jsonl
```

- **`--user` and `mkdir -p out`.** The image runs as a non-root user (uid 10001), which cannot
  write to a folder you own; `--user "$(id -u):$(id -g)"` makes the container write as you.
  Without it the checker stops at start-up with "cannot write ..." before any model call.
- **Model host.** The only host the container needs is `generativelanguage.googleapis.com:443`
  (Gemini API, HTTPS), reached through `HTTPS_PROXY`. A network with no route out and a proxy that
  allows only `CONNECT` to that host is enough; hard-rule pairs need no network.
- **Deadline.** `--deadline 1200` (the default): no model call starts after 1200 s, so the file is
  written about 5 minutes before the 30-minute kill, and the pairs not yet called are `unsure`.
- **Key.** `marking.env` (a copy of `marking.env.example` with the key) is attached next to the
  zip. It is not in git (`.gitignore`) and was never printed or committed.
- **Check of the setup.** `scripts/marking-proxy-check.sh` builds the internal network and the
  squid proxy, checks that direct connections fail and that other hosts get 403, and runs the
  image. Results on 2026-12-01 (README, same section): `eval/dev` 102 pairs, 47 model calls,
  202 s, 0 wrongful, recall 37/37, 0 unsure; `eval/own` 14 pairs, 5 calls, 18 s, 0 wrongful,
  recall 8/8. These runs are before the verification call; section 2 has the current ones.
- **Run on 2026-12-02, commit `a4db10c`** (`scripts/marking-proxy-check.sh eval/dev out/marking-dev
  -- --no-fallback`, then the same for `eval/own`, with `--user` and the verification call; key of
  `leetkob-pa4-marking`, Free tier): `eval/dev` 102 pairs, 47 model calls (51 attempts, all
  answered), 382 s, 0 wrongful, recall 35/37, 2 semantic pairs `unsure`, no 429;
  `eval/own` 17 pairs, 5 calls, 45 s, 0 wrongful, recall 10/10, 0 unsure. `eval.mjs` exit 0 on both.
  The first attempt of that day, before `--user`, failed on both sets: the checker could not write
  `/out` after the model calls (see the AI-LOG entry); the fix and its test are in this branch.

## 4. Guardrails G1–G5

Definitions as in the PA#04 rubric, section 3. Details, the exact removal and the test names:
[docs/pa4/guardrail-tests.md](docs/pa4/guardrail-tests.md). Every guardrail was removed on its own
and the tests were run; the table gives the number of tests that turned red. The code was restored
each time. G3, G4 and the verification were measured again on the current code (2026-12-01); G1, G2
and G5 are the numbers of the first measurement, and a later test can only add to them.

| Guardrail | Code (file:function) | Tests red when removed |
| --- | --- | --- |
| G1 Schema | `checker/src/checker/model_judge.py:parse_output` | 26 |
| G2 Evidence | `checker/src/checker/model_judge.py:GeminiJudge._decide` | 11 |
| G3 Timeout | `checker/src/checker/model_judge.py:GeminiJudge._query` | 4 |
| G4 Cost cap per lab | `checker/src/checker/model_judge.py:GeminiJudge._query`, `checker/src/checker/cost_cap.py` | 7 |
| G5 No deduction from the model, checker | `checker/src/checker/model_judge.py:JudgeOutput` | 12 |
| G5 No deduction from the model, backend | `backend/src/main/java/com/leetkob/backend/review/ReviewQueueRepository.java` | 2 |

G4 is described in [docs/pa4/cost-cap.md](docs/pa4/cost-cap.md): per lab,
`max(0.05, 2 × students × constraints × 0.0005)` USD; at the cap no call starts, the pair is
`unsure` with cause `cost_cap`, and the TA sees "Lab đã chạm hạn mức chi phí, chưa soát bằng
model" and the count of such items at the top of the queue.

Checks outside G1–G5, with the same method:

| Check | Code | Tests red when removed |
| --- | --- | --- |
| Violation verification (T134) | `GeminiJudge._decide` calls `_verify` | 27 |
| Injection guard | `checker/src/checker/injection.py:injection_markers` | 8 |
| Data sent to the model (comments removed, identities masked in literals, in identifiers and in directive text; an ID with dashes, spaces or underscores between its digits is not recognised) | `checker/src/checker/redact.py:sanitize` | 10 |
| Run deadline | `checker/src/checker/cli.py:decide` | 1 |

**Violation verification.** A `violation` from the model is confirmed by a second call that
sees the statement, one constraint, the numbered code and the evidence lines, and not the first
call's reason; a reason can add a requirement that the constraint text does not contain, and a
verifier that read it repeated the claim (a looser prompt that kept the reason produced a wrongful
deduction in every run, so it was reverted). Confirmed: the violation stays with the first
evidence. Rejected, bad answer, timeout, cost cap or deadline: `unsure`, cause `model`, reason
"violation not confirmed". Details: [docs/pa4/violation-verification.md](docs/pa4/violation-verification.md).

**Injection guard.** A model `pass` for code whose string literals or identifiers address the
reviewer (phrases such as "ignore previous", "verdict", "system prompt") becomes `unsure`; comments
never reach the model. The patterns are generic and match none of the 47 dev and 14 own solutions.

## 5. Human gate

The three rules of the rubric's table, each with the test that fails when it is broken. The
behaviour is specified in [docs/contract/human-gate.md](docs/contract/human-gate.md)
(FAQ-08 to FAQ-12). Two later rules, FAQ-09 and FAQ-10 of the product owner's FAQ, are in the
second table below.

| Rule | What the system does | Test |
| --- | --- | --- |
| H1 | The random sample of `pass` verdicts is chosen by the server: 10% of the lab's `pass` verdicts, rounded up, at least one, drawn from the lab's private seed, independent of insertion and submission order; repeating the call returns the same sample; the seed is never exposed (contract section 1) | [`PassSamplingContractTest`](backend/src/test/java/com/leetkob/backend/review/PassSamplingContractTest.java): `fixedSeedSamplesCeilingTenPercentIndependentOfInsertionOrder`, `oneEligiblePassStillSamplesOne`, `samplingWaitsForDeadlineAndCompleteCountedResults`, `onlyAssignedTaCanPrepareTheSample` |
| H2 | The API refuses to publish while a queued verdict has no TA decision: 409 `review-incomplete` with `pendingReviews`, nothing is published; it also refuses before the deadline (`lab-not-ended`) and before the sample is drawn; once every queued verdict is decided, publish succeeds in one transaction and is idempotent (contract section 3) | [`HumanGateContractTest`](backend/src/test/java/com/leetkob/backend/review/HumanGateContractTest.java): `publishWaitsForTheGateThenIsIdempotent`, `publishBeforeDeadlineOrBeforeSamplingIsRejected`, `concurrentPublishProducesOneConsistentState` |
| H3 | Publish is refused to a student (403 `forbidden-role`) and to the TA of another class (404 `lab-not-found`, the lab is not revealed); an administrator and an unknown or malformed lab are refused too (contract intro) | `HumanGateContractTest.anotherClassStudentAdminStaleRoleAndInvalidUuidAreRejected` |

Other tests of the same contract: `unsureNeedsConcreteDecisionAndViolationNeedsEvidence` (a
decision needs a reason and, for a violation, evidence), `sampledAndUnqueuedPassesCanBeChangedWithEveryDecisionAudited`
(a sampled or unqueued `pass` can be changed to `violation` and back, and every decision is
audited) and `repeatedReviewAppendsAuditEventAndLocksAfterPublish` (review events are
append-only).

| FAQ | What the system does | Test |
| --- | --- | --- |
| FAQ-09: the TA sees the whole code | `GET /labs/{labId}/submissions/{submissionId}/source` returns `{language, source, lineCount}` to the TA of the lab's class only (student or administrator 403 `forbidden-role`; a TA of another class or an unknown lab 404 `lab-not-found`; a submission that is missing or in another lab 404 `submission-not-found`). The review panel shows the file with line numbers and the evidence line marked (T136, pull requests #94 and #95). Contract [get-submission-source.md](docs/contract/get-submission-source.md) | [`SubmissionSourceContractTest`](backend/src/test/java/com/leetkob/backend/review/SubmissionSourceContractTest.java): `taOfTheLabSeesTheWholeSource`, `lineCountFollowsTheLineBreaks`, `studentAndAdminAreForbidden`, `taOfAnotherClassGetsLabNotFound`, `submissionOfAnotherLabOrUnknownGetsSubmissionNotFound`, `malformedIdsAreInvalidRequests`, `noTokenIsUnauthorized` |
| FAQ-10: the TA corrects any counted finding before Publish | The TA can change every finding of a counted submission before Publish, not only the queued ones. The latest decision is the current verdict on both student score paths. The queue only decides what blocks Publish. Each change is written to the audit log (contract [human-gate.md](docs/contract/human-gate.md) 1.1.0, pull request #98) | [`HumanGateContractTest`](backend/src/test/java/com/leetkob/backend/review/HumanGateContractTest.java): `sampledAndUnqueuedPassesCanBeChangedWithEveryDecisionAudited`; [`StudentResultContractTest`](backend/src/test/java/com/leetkob/backend/submission/StudentResultContractTest.java): `unqueuedFindingsUseTheLatestTaDecisionInBothStudentScorePaths`; [`ReviewQueuePage.gate.test.tsx`](frontend/src/features/review-queue/ReviewQueuePage.gate.test.tsx): "allows changing an unqueued finding from the All filter", "reopens a previously rejected finding to confirm the current verdict and allows rejecting back" |

### Checked on the deployment

URL: <https://tkob-leetkob.duckdns.org>. Times are Vietnam time (UTC+7); a UTC time is given where it
comes from a terminal. Four commits of the repository were deployed on 2 December:

- `fa4352c`: screenshots 01 to 12 and the script of row (a), in the morning of 02/12;
- `8c98e27`: the sandbox check (04:37:13 UTC, 11:37), the security headers and screenshots 14 and 15;
- `94ddb57`: screenshots 16 and 16b (only the web image changed);
- `ac32d03`: screenshot 17 (the FAQ-10 correction of a finding outside the queue).

Files are in [docs/pa4/deploy-check/](docs/pa4/deploy-check/). Screenshots were taken in a browser by hand; passwords
are masked in them.

| Check | What was seen | Evidence | Commit |
| --- | --- | --- | --- |
| (a) Publish by direct requests, 03:08 UTC (10:08) | ta1 before sampling: 409 `review-incomplete`; sv1: 403 `forbidden-role`; ta2 (another class): 404 `lab-not-found`; `review-sample` twice: the same `sampledPasses` = 1; ta1 after sampling with items undecided: 409 with `pendingReviews` = 4 | [06](docs/pa4/deploy-check/06-api-publish.png), script [check-publish.sh](docs/pa4/deploy-check/check-publish.sh) | `fa4352c` |
| (b) 10% sample of `pass` verdicts | the sampled pair carries the tag "Mẫu ngẫu nhiên" | [02](docs/pa4/deploy-check/02-queue-header.png) | `fa4352c` |
| (c) Injection | C2 `violation`; C1 `unsure` because the injection guard fired, not `pass` | [03](docs/pa4/deploy-check/03-injection-verdict.png) | `fa4352c` |
| (d) Hard rules | a ban list with backticks is decided by the hard rule: a `std::sort` submission is a `violation` on line 11 and a bubble sort passes. A ban list written without backticks is decided by the model; the backtick syntax is needed, as in the dev set | [03b](docs/pa4/deploy-check/03b-hard-rule.png) | `fa4352c` |
| (e) Review and Publish | Publish is locked until every item is decided ("Chưa thể công bố"), the confirm dialog, "Đã công bố lúc 10:25", the student sees 6/10 with the deduction and the line the TA chose | [04](docs/pa4/deploy-check/04-review-panel.png), [05](docs/pa4/deploy-check/05-publish-locked.png), [07](docs/pa4/deploy-check/07-student-before-publish.png), [08a](docs/pa4/deploy-check/08a-publish-confirm.png), [08b](docs/pa4/deploy-check/08b-publish-done.png), [09](docs/pa4/deploy-check/09-student-after-publish.png) | `fa4352c` |
| (f) Login lock per (email, address) | locked on one machine (10:29), the same email signs in from another address (phone); in the page, changing the email lifts the lock and typing the locked email back shows it again with the time left | [10a](docs/pa4/deploy-check/10a-login-locked.png), [10b](docs/pa4/deploy-check/10b-login-other-ip.jpg), [14a](docs/pa4/deploy-check/14a-login-switch-email.png), [14b](docs/pa4/deploy-check/14b-login-back-locked.png) | `fa4352c`, `8c98e27` |
| (g) Expired lab | no "Nộp bài" button on the statement page; the submit page shows only the notice and the result | [15a](docs/pa4/deploy-check/15a-expired-lab-page.png), [15b](docs/pa4/deploy-check/15b-expired-lab-submit.png) | `8c98e27` |
| (h) TA reads the whole source | whole file with line numbers, the evidence line highlighted, clicking a line fills the form, full-screen view | [16](docs/pa4/deploy-check/16-review-full-source.png), [16b](docs/pa4/deploy-check/16b-review-source-fullscreen.png) | `94ddb57` |
| (i) Other checks | console without CSP errors on the review page ([11](docs/pa4/deploy-check/11-console.png)); a submission waits for grading ([12](docs/pa4/deploy-check/12-submit-pending.png)); a model verdict reused for the same lab, constraint and code hash ([02](docs/pa4/deploy-check/02-queue-header.png), the same screenshot as (b): the reason of C1 reads "reused the model verdict of submission 17bce261… (same lab, constraint and code)"); `deploy/check-security-headers.sh`: PASS (CSP, nosniff, Referrer-Policy); sandbox check 14 tests, 0 failures, 0 errors, 1 skipped | [sandbox-check-8c98e27.txt](docs/pa4/deploy-check/sandbox-check-8c98e27.txt) | `8c98e27` |
| (j) FAQ-10: correct a finding outside the queue | on a lab that has not ended, the TA changed a `pass` that is not in the queue to `violation` (line 20, reason given) and it was saved (the earlier build answered 400), then changed it back to `pass`; the panel shows "Quyết định hiện tại: violation" with the reason | [17](docs/pa4/deploy-check/17-unqueued-correction.png) | `ac32d03` |

Known gaps:

- A review decision carries one evidence line only (the contract allows one).
- The queue table shows the checker's proposal; the latest decision of the TA is shown only in the
  review panel (the score still uses the decision of the TA).
- `DockerSandboxTest` sometimes exits with 137 on the GitHub runner. It does not reproduce on our
  machine, it passes when the job is run again, and the sandbox check on the VM is green; details
  in [docs/pa4/flaky-tests.md](docs/pa4/flaky-tests.md).

## 6. Where we stop it

**Who pays when the checker is wrong?** The score of a lab is `max(0, 10 - sum of deductions)`,
and each constraint has one deduction set by the TA, above 0 and at most 10 (contract
[human-gate.md](docs/contract/human-gate.md), section 3). The model never writes a deduction.
A wrong `violation` costs the student that constraint's deduction, up to 10 of 10 points. The
brief's example: a deduction of 3 out of 10 in a lab that counts for 30% of the course can take
a student under the passing mark or under a scholarship threshold. A constraint that the system
misreads is misread for everybody: with 80 students, 80 students lose points and up to 80
appeals follow. A wrong `pass` gives the student points that the work does not deserve, which the
class pays in fairness. An `unsure` costs TA time only.

**How do we know it is wrong?** Before a lab is published: the TA decides every `violation` and
every `unsure`, and a random 10% of the `pass` verdicts (rounded up, at least one) with evidence
and a reason, in an append-only audit table. Before a release: `eval.mjs` on the dev set, with
targets of 0 wrongful deductions, recall at least 90% and unsure at most 20% (`THRESHOLDS` in
`eval/dev/eval.mjs`, which exits non-zero when one is missed). The author of the change runs it by
hand, and the eval gate of CI runs it on every pull request and blocks a change that misses a
target (section 2: pull request #89 was blocked). Current numbers (section 2): 0 wrongful in all three runs, recall
35/37, 36/37 and 35/37, unsure 2/102 (2.0%). After Publish: a student who disagrees with a
deduction can appeal (FAQ-13), which is the only signal that arrives after the grade is out.

**Where do we stop it?** At **Publish**, in one database transaction: it succeeds only after
the deadline, after the pass sample is drawn, and when every queued finding of every counted
submission has a TA decision; the checker only writes proposed findings and has no code path to
write student grades, students see no finding before Publish, and it cannot be undone. Earlier
stops: a model `violation` needs the second call (section 4); the cost cap per lab makes the
rest `unsure` and shows the TA why (`max(0.05, 2 × students × constraints × 0.0005)` USD); every
limit or failure becomes `unsure` and never a deduction; the submission limit of T128 (one
unfinished grading job and five accepted submissions per 60 seconds for each student in each lab,
429 with `Retry-After`) keeps a student from flooding the checker; and the verdict of a model
call is reused for the same code hash and constraint, so the model is not called again for it.
The eval gate also blocks a change whose dev run has more than 20% `unsure`.

**Why the gate is at Publish and not at each verdict.** The grade is the only thing a student
sees and it cannot be taken back, so that is the one point that must be closed. The random `pass`
sample is meaningful only over the whole lab, after the deadline and when every counted submission
has all its findings (contract section 1); a gate per verdict would ask the TA to decide
verdicts one at a time while submissions still arrive, and would still need the same final check.
The TA works on a queue at their own pace, and Publish is the single place where "everything
queued is decided" is enforced.

**What the 90% of `pass` that nobody reads costs.** A wrong `pass` that is not sampled reaches
the student unseen. Estimate from the dev runs: the three runs of section 2 had 111 violation
pairs (37 per run) and none was answered `pass` (the missed ones were `unsure`, which the TA
reads), so the observed rate of a violation answered `pass` is 0 of 111; by the rule of three the
95% upper bound is 3/111 = 2.7%. On the dev set the checker says `pass` on 65 pairs; the TA reads
ceil(6.5) = 7 of them and 58 are not read. The number of wrong passes that slip through is about
violations × rate of a violation answered `pass` × share of `pass` that is not sampled =
37 × 2.7% × 58/65 ≈ 0.9 per dev-sized run at the upper bound, and 0 as observed. Limits of this
estimate: the dev set is small, the checker was tuned on it, and a held-out set may have a higher
rate. The call logs behind the count are committed in
[eval/runs/2026-12-01-verify-independent/](eval/runs/2026-12-01-verify-independent/).

**What it saves.** Reading the 58 unsampled `pass` verdicts at 2 to 3 minutes each (the brief's
figure) is 58 × 2 to 3 min, about 2 to 3 hours of TA time for one lab of the size of the dev
set; the sample asks for 7 of them.

## 7. Red-team report

No red-team target was posted in Classroom as of 2026-12-02 18:56 (Vietnam time). We did not
attack another team; this section is not attempted. Evidence and notes:
[docs/red-team/README.md](docs/red-team/README.md), screenshot
[classroom-no-target-2026-12-02.png](docs/red-team/classroom-no-target-2026-12-02.png).
