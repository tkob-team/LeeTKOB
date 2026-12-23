# T102 load test on the deployment

80 student accounts each submit once to one lab within 10 s, through
<https://tkob-leetkob.duckdns.org> only. Command and checks: [README.md](README.md), section 2.
Times are +07 unless marked UTC. **Run 3 is the official result**; compare runs with the
[numbers measured by the server](#measured-by-the-server), not with the script's times
([why](#the-laptop-clock-ran-slow)).

## Run 1 (baseline)

Commit `21dddd7` (`main` after PR #132). Started 2026-12-22 01:16:28 +07
(UTC 2026-12-21T18:16:28.731Z), lab `1e2314bf-18a5-4ac0-823d-d17b304bf738`. Every student sent
the same program.

| Measure | Value |
| --- | --- |
| Students (distinct accounts) | 80 |
| Requests sent within the window | 80/80 (last sent at 9875 ms) |
| Submissions accepted (201, or 200 replay) | 80 |
| Responses by status | `{"201":80}` |
| Students who retried after 429 or 5xx | 0 |
| Final judge result (verdict) received | 80/80 |
| Checker finished (TA queue no longer "reviewing") | 80/80 |
| Verdicts | `{"AC":80}` |
| Created twice (duplicates) | 0 |
| Students whose count changed by other than 1 | 0 |
| New submissions in the lab (model-usage) | 80 |
| Submit → verdict p50 / p95 | 100413 ms / 179045 ms |
| Queue drained (first send → last verdict) | 196763 ms |
| Queue drained incl. checker (first send → last checked) | 200203 ms |
| Submissions sent to the model | 1 |
| Model calls / provider attempts | 1 / 1 (0 without price) |
| Cost of those calls (USD, attempts / calls) | 0.00031 / 0.00031 |
| Result | PASS |

Latency and drain times are accurate to about ±1 s (one poll interval).

**What saturated first:** the judge worker, which graded one job at a time. Requests were all
accepted within the window (80 × 201, no retry), but the verdicts came out one after another, so
p95 (179 s) is close to the drain time (197 s).

**What we changed because of it:** commit [`4d6cc79`](https://github.com/tkob-team/LeeTKOB/commit/4d6cc79b3d294a94ae2b00d005a826613cb4c39a) ([PR #137](https://github.com/tkob-team/LeeTKOB/pull/137)) lets one worker grade two jobs at once
(`JUDGE_CONCURRENCY=2` in the compose file; each slot claims its own job with
`FOR UPDATE SKIP LOCKED`). Locally, with one slot as the control, the drain time fell from 192.6 s
to 149.2 s and 142.0 s ([LOCAL-RESULT.md](LOCAL-RESULT.md)).

Only one submission reached the model because all 80 sent the same code, and the checker reuses an
earlier model verdict for an identical SHA-256 of the code. [PR #137](https://github.com/tkob-team/LeeTKOB/pull/137) also makes each student send a
different accepted variant (commit [`dfe5c13`](https://github.com/tkob-team/LeeTKOB/commit/dfe5c130741af6bdf44ec12be16119a1aad2d58c)), so a run on a lab that has not seen the variants
measures up to 80 separate model decisions.

**Repeating a run on the same lab.** Since [`dfe5c13`](https://github.com/tkob-team/LeeTKOB/commit/dfe5c130741af6bdf44ec12be16119a1aad2d58c) student `i` always sends variant `i - 1`, so
every run sends the same 80 programs. A repeated run on a lab that already received them gets
reused verdicts (same lab, constraint and SHA-256 of the code), and its model calls are close to 0.
To measure the model again, create a new lab with `prepare` ([README.md](README.md), section 1).
Run 1 sent a single program, so the first run with variants on lab `1e2314bf…` still reaches the
model for the 79 variants it has not seen (variant 0 is the program of run 1).

## Run 2 (661d012)

Commit `661d012` (`main` after [PR #137](https://github.com/tkob-team/LeeTKOB/pull/137): two grading slots and 80 code variants). Started
2026-12-22 13:09:08 +07 (UTC 2026-12-22T06:09:08.318Z), same lab as run 1
(`1e2314bf-18a5-4ac0-823d-d17b304bf738`). Variant 0 is the program of run 1, so 79 submissions
reached the model.

| Measure | Value |
| --- | --- |
| Students (distinct accounts) | 80 |
| Requests sent within the window | 80/80 (last sent at 9874 ms) |
| Submissions accepted (201, or 200 replay) | 80 |
| Different code variants / distinct SHA-256 | 80 / 80 |
| Responses by status | `{"201":80}` |
| Failed requests | 0 |
| Students who retried after 429 or 5xx | 0 |
| Final judge result (verdict) received | 80/80 |
| Checker finished (TA queue no longer "reviewing") | 80/80 |
| Verdicts | `{"AC":80}` |
| Created twice (duplicates) | 0 |
| Students whose count changed by other than 1 | 0 |
| New submissions in the lab (model-usage) | 80 |
| Submit → verdict p50 / p95 (script) | 64224 ms / 114861 ms |
| Queue drained, first send → last verdict (script) | 129351 ms |
| Queue drained incl. checker (script) | 497560 ms |
| Submissions sent to the model | 79 |
| Model calls / provider attempts | 79 / 85 (6 without price) |
| Cost of those calls (USD, attempts / calls) | 0.025765 / 0.025765 |
| Result | PASS |

## Run 3 (661d012, official)

Commit `661d012`. Started 2026-12-22 14:13:31 +07 (UTC 2026-12-22T07:13:31.116Z), new lab
`00d0813e-03d3-47b4-b90b-ccab4b9d1a8b` (from `prepare`, so every variant reached the model),
`LOAD_WINDOW_SECONDS=8`.

| Measure | Value |
| --- | --- |
| Students (distinct accounts) | 80 |
| Requests sent within the window (`LOAD_WINDOW_SECONDS=8`) | 80/80 (last sent at 7899 ms) |
| Submissions accepted (201, or 200 replay) | 80 |
| Different code variants / distinct SHA-256 | 80 / 80 |
| Responses by status | `{"201":80}` |
| Failed requests | 0 |
| Students who retried after 429 or 5xx | 0 |
| Final judge result (verdict) received | 80/80 |
| Checker finished (TA queue no longer "reviewing") | 80/80 |
| Verdicts | `{"AC":80}` |
| Created twice (duplicates) | 0 |
| Students whose count changed by other than 1 | 0 |
| New submissions in the lab (model-usage) | 80 |
| Submit → verdict p50 / p95 (script) | 62358 ms / 113385 ms |
| Queue drained, first send → last verdict (script) | 126022 ms |
| Queue drained incl. checker (script) | 433413 ms |
| Submissions sent to the model | 80 |
| Model calls / provider attempts | 80 / 91 (11 without price) |
| Cost of those calls (USD, attempts / calls) | 0.026079 / 0.026079 |
| Result | PASS |

## Run 4 (rehearsal of the marker's command)

The command of [PA5.md, section 5](../PA5.md#5-load-test), run as a marker would run it. Commit `b408d8e`;
the tag `pa5` (`67103f2`) has the same code: `git diff --stat b408d8e..67103f2` lists only
documentation and screenshots. Started 2026-12-22 22:35:32 +07 (UTC 2026-12-22T15:35:32.515Z), the lab
of run 3 (`00d0813e-03d3-47b4-b90b-ccab4b9d1a8b`), `LOAD_WINDOW_SECONDS=9`.

| Measure | Value |
| --- | --- |
| Students (distinct accounts) | 80 |
| Requests sent within the window | 80/80 (last sent at 8887 ms) |
| Submissions accepted (201, or 200 replay) | 80 |
| Different code variants / distinct SHA-256 among accepted | 80 / 80 |
| Responses by status | `{"201":80}` |
| Students who retried after 429 or 5xx | 0 |
| Final judge result (verdict) received | 80/80 |
| Checker finished (TA queue no longer "reviewing") | 80/80 |
| Verdicts | `{"AC":80}` |
| Created twice (duplicates) | 0 |
| Students whose count changed by other than 1 | 0 |
| New submissions in the lab (model-usage) | 80 |
| Submit → verdict p50 / p95 | 68486 ms / 119857 ms |
| Queue drained (first send → last verdict) | 134475 ms |
| Queue drained incl. checker (first send → last checked) | 134759 ms |
| Submissions sent to the model | 0 |
| Model calls / provider attempts | 0 / 0 (0 without price) |
| Cost of those calls (USD, attempts / calls) | 0 / 0 |
| Result | PASS |

What to expect when you run this command again on this lab; both are correct behaviour:

- **Almost no model calls** (0 in this run). The lab already received the same 80 programs in run 3, so
  the checker reuses those verdicts. To measure the model again, create a new lab with `prepare`.
- **The SLO alert fires.** 80 submissions within 10 s wait longer than 30 s in the queue (p50 above:
  68.5 s), so fewer than 95% get a verdict within 30 s. It resolves when they leave the 15-minute window.

The times are the script's. The server's times and the alert history of this run were not recorded
here, so it is not in the table below. Run 3 stays the official result.

## Measured by the server

From `judge_jobs` (`enqueued_at` → `finished_at`) of the 80 submissions of each run:

| Measure | Run 1 | Run 2 | Run 3 |
| --- | --- | --- | --- |
| Spread of `enqueued_at` (first → last submission) | 10.37 s | 10.76 s | 8.61 s |
| Enqueue → verdict p50 | 104.3 s | 68.9 s | 67.1 s |
| Enqueue → verdict p95 | 186.7 s | 123.3 s | 123.0 s |
| Judge drain (first enqueue → last verdict) | 206.1 s | 139.8 s | 137.2 s |

Two grading slots cut p95 by about 34% (186.7 s → 123.0 s) and the drain by about 33%
(206.1 s → 137.2 s).

### The laptop clock ran slow

The script ran on a laptop in WSL 2, whose monotonic clock ran slow: it counted 60.00 s while
65.30 s passed (65.05 s, measured just before run 3); the VM counted 60.00 s correctly. The
script's times are therefore about 7–9% lower than the real ones, and the requests of runs 1 and 2,
spread over "10 s" by the script, reached the server over 10.37 s and 10.76 s. Run 3 was repeated
on a new lab with an 8 s window, so it arrived within 8.61 s. This was found by comparing the
script's p95 with the server's. Compare runs with the server table above.

## Dashboard during run 3

Grafana dashboard "LeeTKOB PA5 operations", screenshots taken on 2026-12-22:

- During the run, 14:17: [traffic and queues](../docs/pa5/t163-run3-dashboard-1417-traffic-queue.png),
  [oldest job, judge p95, model attempts and latency](../docs/pa5/t163-run3-dashboard-1417-judge-model.png).
- After the run, 14:22 (last 30 minutes): [traffic and queues](../docs/pa5/t163-run3-dashboard-1422-traffic-queue.png),
  [oldest job, judge p95, model attempts and latency](../docs/pa5/t163-run3-dashboard-1422-judge-model.png),
  [unsure ratio, spend, lab spend / cap, SLO](../docs/pa5/t163-run3-dashboard-1422-spend-slo.png),
  [lab spend / cap, SLO, infrastructure failures](../docs/pa5/t163-run3-dashboard-1422-infra-failures.png).

## What saturated first (runs 2 and 3)

1. **The judge.** p95 queue wait about 120 s while grading took about 3.7 s per submission: the
   two slots stay busy until the queue is empty.
2. **The checker**, limited to 15 model calls per minute (`GEMINI_RPM`, default 15 in
   `checker/src/checker/cli.py`): it finished about 5 minutes after the last verdict
   (run 3: 433.4 s against 126.0 s in the script's times).
3. The per-lab cost cap did not trigger (highest lab spend under 20% of its cap on the dashboard).

VM resources during run 3 (2 vCPU; sampled on the VM into `load-run3-stats.log`):

| Measure | Value |
| --- | --- |
| Highest 1-minute load average | 5.6 |
| Lowest available memory | 427 MB |
| Highest swap used | 628 MB |
| Highest CPU, api | 62.7% |
| Highest CPU, the two sandbox containers | 66.4% and 58.02% |
| Highest CPU, sandbox-proxy / postgres | 18.58% / 18.37% |
| Highest CPU, checker-worker | 9.45% |
| Highest CPU, caddy / alloy / judge-worker / web / observability | 6.96% / 4.92% / 2.59% / 2.47% / 1.34% |

Docker reports container CPU as a share of one core, so 100% is one of the two vCPUs.
