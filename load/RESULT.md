# T102 load test on the deployment

80 student accounts each submit once to one lab within 10 s, through
<https://tkob-leetkob.duckdns.org> only. Command and checks: [README.md](README.md), section 2.
Times are +07 unless marked UTC.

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

**What we changed because of it:** commit `4d6cc79` (PR #137) lets one worker grade two jobs at once
(`JUDGE_CONCURRENCY=2` in the compose file; each slot claims its own job with
`FOR UPDATE SKIP LOCKED`). Locally, with one slot as the control, the drain time fell from 192.6 s
to 149.2 s and 142.0 s ([LOCAL-RESULT.md](LOCAL-RESULT.md)).

Only one submission reached the model because all 80 sent the same code, and the checker reuses an
earlier model verdict for an identical SHA-256 of the code. PR #137 also makes each student send a
different accepted variant (commit `dfe5c13`), so a run on a lab that has not seen the variants
measures up to 80 separate model decisions.

**Repeating a run on the same lab.** Since `dfe5c13` student `i` always sends variant `i - 1`, so
every run sends the same 80 programs. A repeated run on a lab that already received them gets
reused verdicts (same lab, constraint and SHA-256 of the code), and its model calls are close to 0.
To measure the model again, create a new lab with `prepare` ([README.md](README.md), section 1).
Run 1 sent a single program, so the first run with variants on lab `1e2314bf…` still reaches the
model for the 79 variants it has not seen (variant 0 is the program of run 1).

## Run 2 (661d012)

Commit `661d012` (`main` after PR #137, with `JUDGE_CONCURRENCY=2` and 80 code variants).

TODO(T163): start time (+07 and UTC), lab id, then the table below from the report of the run.

| Measure | Value |
| --- | --- |
| Students (distinct accounts) | TODO(T163) |
| Requests sent within the window | TODO(T163) |
| Submissions accepted (201, or 200 replay) | TODO(T163) |
| Different code variants / distinct SHA-256 | TODO(T163) |
| Final judge result (verdict) received | TODO(T163) |
| Checker finished | TODO(T163) |
| Failed requests and their status codes | TODO(T163) |
| Students who retried after 429 or 5xx | TODO(T163) |
| Created twice (duplicates) | TODO(T163) |
| Submit → verdict p50 / p95 | TODO(T163) |
| Queue drained (first send → last verdict / last checked) | TODO(T163) |
| Submissions that reached the model | TODO(T163) |
| Model calls / provider attempts | TODO(T163) |
| Cost (USD) | TODO(T163) |
| Result | TODO(T163) |

- Dashboard during the run: TODO(T163): screenshot under `docs/pa5/` and link.
- SLO alert during the run: TODO(T163): fired or not, Alert History entry.
- What saturated first: TODO(T163): from the dashboard (queue depth, judge p95, model latency).
- Compared with run 1: TODO(T163).
