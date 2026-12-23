# PA#05 evidence

Team: `23120255-23120262-23120264`. This file lists what a grader needs to check PA#05. Commands are
the ones in the [README](README.md). Where a number comes from a file, the file is named.
Accounts for the site and for Grafana: see `ACCESS.md` in the zip (not in Git).

## 1. Deployment

- Site: <https://tkob-leetkob.duckdns.org>
- Version: <https://tkob-leetkob.duckdns.org/api/version> returns the deployed commit
  ([contract](docs/contract/get-version.md)); the page footer shows its first 7 characters. On
  2026-12-22 12:40 +07 it returned `661d012cd65ed1a12c75e563a7232e099e9c60f9` (`main` after PR #137,
  with #134 to #137). The submitted version is the tag `pa5`: `/api/version` must return the same
  SHA as `git rev-parse 'pa5^{commit}'`. On 2026-12-22 17:09 +07 the deployment ran `dc6290e`
  (`main` after PR #145). On 2026-12-22 19:16 +07 the deployment ran `b408d8e` (`main` after
  PR #146).
- The load test ([section 5](#5-load-test)) ran on `661d012`. What changed since then
  (`git diff --stat 661d012..origin/main`):
  - `frontend/`: the TA review page requests the review sample (PR #141), appeal views, lab list
    grouped by class (PR #143), paging of long lists (PR #144) and the admin "Tạo tài khoản" form
    (PR #145).
  - `backend/`: `GET /student/labs` returns `classId` for each lab (one more column in the student
    lab list query of `SubmissionRepository`), and the new `POST /admin/users`
    (`AdminUserController`, `AdminUserService`, problem type `email-already-exists`) with its tests.
  - Appeal records carry `reviewerName`, the display name of the TA who resolved the appeal (null
    while pending), shown on the TA appeal page ([PR #146](https://github.com/tkob-team/LeeTKOB/pull/146),
    [contract](docs/contract/appeals.md) 1.1.0; one left join in `AppealRepository`, no migration).
  - Not changed, checked with the same diff: submission creation, the judge (`backend/.../judge`),
    the checker (`checker/`), database migrations and Compose files. The rest is the Grafana
    provisioning files in `deploy/grafana/`, the CI Maven cache action, `.gitignore` and
    documentation.
- Deploy, from the clone on the VM ([README, Deployment runbook](README.md#deployment-runbook),
  step 5):

  ```sh
  git pull --ff-only && sh deploy/release.sh   # build the checked-out commit, tag it by SHA, wait for /api/version
  sh deploy/release.sh rollback                # start the previous tag again and check /api/version
  ```

- Configuration per environment (names only in Git, values never): the table "Where each
  environment's configuration lives" in the [README](README.md#deployment-runbook). Production
  values are in `deploy/.env` on the VM only (names in [deploy/.env.example](deploy/.env.example));
  development uses an untracked `.env` (names in [.env.example](.env.example)); CI uses the
  repository secrets `GEMINI_API_KEY` and `GEMINI_API_KEY_RELEASE`.
- Rollback, checked on the VM twice on 2026-12-21 (the second time across migrations V9 and V10):
  [docs/pa5/rollback-check.md](docs/pa5/rollback-check.md).
- `main` ruleset `main-protection`, exported with `gh api repos/tkob-team/LeeTKOB/rulesets/26913957`
  (GET only) on 2026-12-22 05:57 UTC: [docs/pa5/ruleset-main-protection.json](docs/pa5/ruleset-main-protection.json).
  Pull request required, merge commit only (`allowed_merge_methods: ["merge"]`; squash and rebase
  were removed on 2026-12-22, ruleset `updated_at` 05:54 UTC); required checks `lint`,
  `format-check`, `typecheck`, `test`, `secrets`, `eval`, `sandbox`, up to date with `main`; no
  bypass actors.

## 2. FAQ entries we rely on

From [LeeTKOB-FAQ](https://github.com/tkob-team/LeeTKOB-FAQ/blob/main/FAQ.md):

| Entry | What the app does because of it |
| --- | --- |
| [FAQ-08](https://github.com/tkob-team/LeeTKOB-FAQ/blob/main/FAQ.md#faq-08) | Students see constraint results only after publish, as deductions with lines and reason; never rejected proposals, `unsure` or their sample membership. |
| [FAQ-09](https://github.com/tkob-team/LeeTKOB-FAQ/blob/main/FAQ.md#faq-09) | The TA sees the cause of each `unsure` (model, schema, evidence mismatch, timeout, cost cap) and must pick `pass` or `violation` with at least one evidence line. |
| [FAQ-10](https://github.com/tkob-team/LeeTKOB-FAQ/blob/main/FAQ.md#faq-10) | The queue holds every `violation`, every `unsure` and a random 10% (rounded up) of `pass` verdicts; any verdict can be changed before publish, and each change is logged. |
| [FAQ-11](https://github.com/tkob-team/LeeTKOB-FAQ/blob/main/FAQ.md#faq-11) | Score = 10 minus the deductions, at least 0; a constraint is deducted once per submission, with its own amount. |
| [FAQ-12](https://github.com/tkob-team/LeeTKOB-FAQ/blob/main/FAQ.md#faq-12) | Publish is per lab, after the deadline and with an empty queue, and repeating it changes nothing; afterwards only per-submission corrections with a reason. |
| [FAQ-13](https://github.com/tkob-team/LeeTKOB-FAQ/blob/main/FAQ.md#faq-13) | A student appeals one deduction within 7 days of publish, with an explanation; the TA accepts or rejects it with a reason. |
| [FAQ-14](https://github.com/tkob-team/LeeTKOB-FAQ/blob/main/FAQ.md#faq-14) | A rejected appeal cannot be reopened; the TA can still correct the grade. |

## 3. Observability

- Dashboard: <https://fondmoss2861.grafana.net/d/leetkob-pa5-ops/leetkob-pa5-operations>
- Alert: <https://fondmoss2861.grafana.net/alerting/grafana/leetkob-pa5-judge-slo/view>
- Viewer account: see `ACCESS.md` in the zip.
- Logs of one submission: in Loki, `{job="leetkob"} | json | submission_id="<UUID>"`.
- Trace of one submission: in Tempo, search the submission UUID without hyphens (it is the trace
  ID). Spans: request acceptance, queue wait, judge grading, sandbox compile/run, verdict
  persistence, checker constraint, hard rule, semantic analysis, model attempt (with cost), finding
  persistence ([deploy/OPERATIONS.md](deploy/OPERATIONS.md), T161).
- Evidence: [docs/pa5/t161-observability-local-check.md](docs/pa5/t161-observability-local-check.md)
  (12 dashboard panels read back, a controlled alert drill that fired and recovered in Grafana Cloud
  on 2026-12-22 04:19:10 and 04:20:10 +07, a synthetic 12-span trace) and
  [docs/pa5/t161-grafana-api-evidence.json](docs/pa5/t161-grafana-api-evidence.json).
- Viewer account, checked by Hiep on 2026-12-22 18:46–18:49 +07 in a private browser window: sign-in
  without a code, role Viewer. The dashboard shows data, Loki returns 12 lines for
  `33e0c108-78b6-479e-9539-2f8d8ceb2ab1`, Tempo shows its trace with 16 spans across 3 services, and
  the SLO alert history is readable. Screenshots: [dashboard](docs/pa5/t163-viewer-dashboard-1846.png),
  [trace](docs/pa5/t163-viewer-trace-33e0c108-1847.png),
  [alert history](docs/pa5/t163-viewer-alert-history-1848.png),
  [logs](docs/pa5/t163-viewer-logs-33e0c108-1848.png). Loki and Tempo search the last hours by
  default: pick a range that contains 2026-12-22 12:24 +07.
- A real submission on the deployment, `33e0c108-78b6-479e-9539-2f8d8ceb2ab1` (2026-12-22, about
  12:24 +07): the Loki query returns 12 log events (API, judge worker, checker worker), and the
  trace `33e0c10878b6479e95392f8d8ceb2ab1` in Tempo has 16 spans across api, judge-worker and
  checker-worker. It has two model attempts: the first ended with `server_error`, the second was
  `answered` and cost USD 0.000326.
  Screenshots: [Loki query](docs/pa5/t163-logs-33e0c108-query.png),
  [log events](docs/pa5/t163-logs-33e0c108-events.png), [trace and spans](docs/pa5/t163-trace-33e0c108-spans.png),
  [the answered model attempt span](docs/pa5/t163-trace-33e0c108-model-attempt.png).

## 4. SLO and alert

- SLO: at least 95% of eligible submissions get a stored verdict within 30 s, over a rolling
  15-minute window. A job becomes eligible 30 s after it is enqueued; a job still unfinished or
  finished late counts as a miss; an empty window is no data, not a breach
  ([deploy/OPERATIONS.md](deploy/OPERATIONS.md)).
- Alert: Grafana rule on the latest `leetkob_judge_slo_ratio_15m`, fires below 0.95, evaluated
  every 1 minute with no pending period; no-data and error states are not reported as a breach.
  Entering or leaving firing also writes a `judge_turnaround_slo` event to the service log.
- A second alert, [judge infrastructure failures](https://fondmoss2861.grafana.net/alerting/grafana/leetkob-pa5-judge-infra-failures/view),
  fires when `leetkob_judge_infrastructure_failures_15m` is above 0
  ([deploy/grafana/pa5-infra-alert.template.json](deploy/grafana/pa5-infra-alert.template.json)).
- The SLO alert fired for real during load run 2 (2026-12-22, +07):

  | Event | Firing | Resolved |
  | --- | --- | --- |
  | `judge_turnaround_slo` log event (Loki) | 13:09:59 (ratio 0.2, 80 jobs) | 13:24:30 (ratio 1) |
  | Grafana Alert History | 13:11:10 Normal → Alerting | 13:25:10 Alerting → Normal |

  Screenshots: [Loki query](docs/pa5/t163-slo-alert-log-query-1328.png),
  [both log events](docs/pa5/t163-slo-alert-log-events-1328.png),
  [Alert History](docs/pa5/t163-slo-alert-history-1331.png) (also shows the 04:19 / 04:20 local drill).
  80 submissions in 10 s with about 120 s of queue wait cannot meet 95% within 30 s, so the SLO
  is breached on purpose by the load test. The queue was empty at 13:11, but the alert only
  resolved at 13:24, when the 80 submissions had left the 15-minute window and a new submission
  met the SLO (ratio 1 over 1 job).
- It fired a second time during load run 3: Alert History shows Normal → Alerting at 14:15:10
  (ratio 0.2) and Alerting → Normal (Missingseries) at 14:31:10. That second change came because no
  submission was left in the window, not because the SLO was met again
  ([alert history seen as Viewer](docs/pa5/t163-viewer-alert-history-1848.png)).
- With no submission in the last 15 minutes Grafana shows the rule as "DatasourceNoData" (No data).
  That is not an SLO breach. To see both firings, choose the range 2026-12-22 12:00–14:35 +07.

## 5. Load test

80 student accounts each submit once to one lab within 10 s through the public URL. Full runbook,
including how the class, the 80 accounts and the lab are prepared: [load/README.md](load/README.md).
The lab and class below are the ones of run 3, the official run. `TA_EMAIL`, `TA_PASSWORD` and
`LOAD_SEED_SECRET`: see ACCESS.md in the zip. `LOAD_WINDOW_SECONDS=9` leaves a margin under the
10 s of the rubric (see the clock note in [load/RESULT.md](load/RESULT.md)). Secrets are typed without echo and passed by name only.
Run the block line by line: each `read -rs` waits for a secret.

```sh
docker build -t leetkob-load load
export BASE_URL=https://tkob-leetkob.duckdns.org LAB_ID=00d0813e-03d3-47b4-b90b-ccab4b9d1a8b \
  LOAD_CLASS_ID=209731a3-1e52-49da-8bf0-946257c81288 TA_EMAIL=<see ACCESS.md in the zip>
read -rs LOAD_SEED_SECRET; export LOAD_SEED_SECRET
read -rs TA_PASSWORD; export TA_PASSWORD
docker run --rm --read-only --cap-drop ALL --security-opt no-new-privileges \
  -e BASE_URL -e LAB_ID -e LOAD_CLASS_ID -e LOAD_SEED_SECRET -e TA_EMAIL -e TA_PASSWORD \
  -e LOAD_WINDOW_SECONDS=9 \
  leetkob-load > load-report.md
unset LOAD_SEED_SECRET TA_PASSWORD
```

The raw report goes to `load-report.md` (ignored by Git). [load/RESULT.md](load/RESULT.md) is
written by hand: the numbers are copied from the report, with the analysis.

Results (run 3 is official: 80/80 accepted and judged, 0 failed, 0 duplicates, server-measured
p95 123.0 s and drain 137.2 s, 80 submissions sent to the model for USD 0.026079), the bottleneck
and what changed because of it: [load/RESULT.md](load/RESULT.md).
Dashboard during run 3: [14:17](docs/pa5/t163-run3-dashboard-1417-traffic-queue.png),
[14:17, judge and model](docs/pa5/t163-run3-dashboard-1417-judge-model.png); after it, 14:22:
[traffic](docs/pa5/t163-run3-dashboard-1422-traffic-queue.png),
[judge and model](docs/pa5/t163-run3-dashboard-1422-judge-model.png),
[spend and SLO](docs/pa5/t163-run3-dashboard-1422-spend-slo.png),
[infrastructure failures](docs/pa5/t163-run3-dashboard-1422-infra-failures.png).
Local runs: [load/LOCAL-RESULT.md](load/LOCAL-RESULT.md).

## 6. Walkthrough, post-mortem and video

- Walkthrough of the six steps on the deployment, 2026-12-22, with screenshots:
  [docs/pa5/t164-walkthrough-handoff.md, Result](docs/pa5/t164-walkthrough-handoff.md#result).
  It found that the TA page never requested the review sample; fixed in PR #141 and checked
  again through the UI only on `350bdb8`.
- Steps 2 and 6 expect a refused appeal, and the UI has no appeal form in those cases (before
  publication, and on another student's submission). To check them yourself, sign in as the student
  with `POST /api/auth/login` ([contract](docs/contract/post-auth-login.md)), then send
  `POST /api/labs/<lab>/submissions/<submission>/appeals/C1` with `{"reason":"..."}`
  ([contract](docs/contract/appeals.md)). Accounts: see ACCESS.md in the zip. Needs `curl` and `jq`;
  the password is read without echo and the token is never printed. Run the block line by line:
  `read -rs` waits for the password.

  ```sh
  BASE=https://tkob-leetkob.duckdns.org/api
  EMAIL=<student email, see ACCESS.md in the zip>
  LAB=<lab UUID>  SUB=<submission UUID>
  read -rs PASSWORD
  TOKEN=$(jq -n --arg e "$EMAIL" --arg p "$PASSWORD" '{email: $e, password: $p}' |
    curl -s "$BASE/auth/login" -H 'Content-Type: application/json' --data @- | jq -r .token)
  unset PASSWORD
  curl -s -w '\n%{http_code}\n' -X POST "$BASE/labs/$LAB/submissions/$SUB/appeals/C1" \
    -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
    --data '{"reason":"Check from the PA5 walkthrough"}'
  unset TOKEN
  ```

  Expected: step 2 (the student's own submission, lab not yet published) is 409
  `lab-not-published`; step 6 (student 1 with student 2's submission) is 404 `submission-not-found`.

- Post-mortem: [docs/postmortem/2026-12-09-sandbox-exit-137.md](docs/postmortem/2026-12-09-sandbox-exit-137.md).
- Video of the six steps: <https://youtu.be/U-jvY18RqsQ> (9:21, unlisted, recorded 2026-12-23 01:25 +07
  on `67103f2`, the commit of the tag `pa5`).
- How to write a constraint that the hard rule decides. The hard rule only takes a constraint that
  starts with "Do not use" or "Do not call" and has each banned name in backticks
  ([checker/src/checker/hard_rules.py](checker/src/checker/hard_rules.py), `banned_names`). Any other
  wording, including Vietnamese, goes to the model. Type the backticks as shown:

  ```text
  Do not call `std::sort` or `qsort`.
  ```

  The quick way: on the TA page that creates a lab, press "Nhập thư mục" and choose
  `eval/dev/problems/sort-merge`. Its C1 is written this way and its C2 goes to the model. The
  walkthrough of 2026-12-22 used deductions of 2 and 3; the video uses 3 and 4, as in that folder.

## 7. Feedback addressed

| Feedback | What we changed |
| --- | --- |
| PA#3 C7, PA#4 C3: commits split or merged after the work was done | AGENTS.md rule: one commit is one complete part with its tests, committed as soon as it works; never squash or rewrite afterwards (AI-LOG, 2026-12-18 "Agent rules from the PA#3 and PA#4 feedback"). |
| PA#4 C1: `eval` was a required check, but nothing in the repository showed it | AGENTS.md rule: a change outside the repository adds its exported JSON or a screenshot to `docs/`; the ruleset export is in section 1. |
| PA#3: no per-lab limit on model calls | Per-lab cost cap checked before every model call, retries and fallbacks included; at the cap no call starts and the pair is `unsure` with cause `cost_cap` ([checker/src/checker/cost_cap.py](checker/src/checker/cost_cap.py), [docs/pa4/cost-cap.md](docs/pa4/cost-cap.md)); the dashboard panel "Highest lab spend / cap" shows it. |
| PA#4: the eval must run when the eval gate's own scripts change | PR [#120](https://github.com/tkob-team/LeeTKOB/pull/120) (T146): `scripts/ci-eval-gate.sh`, `scripts/eval-cost-summary.mjs` and `scripts/eval-gate-decide.sh` are part of the content that triggers the eval (`scripts/eval-gate-decide.sh`, tested by `scripts/test-eval-gate-cache.sh`). |
| Red team report on our deployment (AWAD-2Vinh-1Duong) | Limit cause per test (CPU, wall, output) shown to the student; all 14 scenarios answered in [docs/pa5/red-team-followup.md](docs/pa5/red-team-followup.md). |

## 8. Known limitations

- An account cannot change or reset its password. The admin creates accounts with a one-time
  password shown once (PR #145, [docs/contract/admin-users.md](docs/contract/admin-users.md)).
- No self-registration for students (T147).
- No CSV import of a class roster (T149).
- The UI does not say how a constraint must be written for the hard rule to decide it (English
  prefix, names in backticks, see [section 6](#6-walkthrough-post-mortem-and-video)). A ban written
  another way is still checked, but by the model.
- Long lists are paged in the client: the API still returns the whole list, so paging shortens
  the screens but not the responses or the queries. The review queue is the exception; it is paged
  by the server.
