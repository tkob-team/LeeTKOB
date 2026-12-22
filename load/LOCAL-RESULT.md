# T102 local sandbox verification

| Field | Observed result |
| --- | --- |
| Start | 27 Nov 2026, 15:06:49 ICT |
| Environment | Local PostgreSQL, API, sandbox proxy, judge worker and synthetic class |
| Synthetic students | 80 |
| Valid HTTP 201 receipts | 80 of 80 |
| Last request start | 9006.6 ms after workload start |
| Server receipt timestamp span | 8982 ms |
| API receipt p95 | 50.0 ms |
| Unique students / submissions / judge jobs | 80 / 80 / 80 |
| Terminal verdicts / grading samples | 80 / 80 |
| Grading p95 | 1975.2 ms |
| Reconciliation | PASS |

The local driver used 80 accounts created by the load seed. The p95 grading value
excludes queue wait. The reconciliation ran after the local judge queue drained.
The deployed run and its separate RESULT.md remain for VM verification.

> Note (2026-12-22): the runs on the VM are done; their results are in [RESULT.md](RESULT.md)
> (run 3 is the official run).


## Receipt manifest verification

A fresh Compose run on 27 Nov 2026 at 15:31:03 ICT produced 80 distinct receipts.
The server receipt timestamp span was 9001 ms and API receipt p95 was 29.9 ms.
After the queue drained, the audit matched all 80 receipt IDs, students and timestamps
to 80 finished jobs. There were no extra submissions. Grading p95 was 783.7 ms.

The same audit returned false while jobs were still running. After one receipt ID was
replaced in a copy of the manifest, it returned false with 79 matches and one extra
submission. These are local verification results.


## Container run over the public route (T102 step 1, 21 Dec 2026)

Commit `b51fd44` (branch `feat/t102-load-container`), image `leetkob-load` from `load/Dockerfile`.
Run 1 started 22 Dec 2026, 00:30:29 ICT (17:30:29 UTC, 21 Dec); run 2 followed on the same lab.

Environment: `deploy/docker-compose.yml` on this machine (WSL 2, Docker Desktop) as project
`leetkob-t102` with PostgreSQL, API, judge worker, sandbox proxy, checker worker and nginx (`web`),
without Caddy; one judge worker. **`MODEL_OFF=1`**: no model key was set, so the checker answers
`unsure` for the semantic constraint without calling a model, and the model and cost rows are 0 by
design. The container reached nginx as `http://web` on the stack network, the same path that
Caddy forwards to on the deployment; it had no mount and no tunnel.

Setup, all through the API except the seed job: `seed` for the admin and TA accounts; the admin
created a class and assigned `ta1@leetkob.test`; `seed-load` created the 80 students (80 rows in
`class_members`); the TA created the lab from `lab-json` (two tests, constraints C1 and C2).

```sh
docker run --rm --read-only --cap-drop ALL --security-opt no-new-privileges \
  --network leetkob-t102_default \
  -e BASE_URL -e LAB_ID -e LOAD_CLASS_ID -e LOAD_SEED_SECRET -e TA_EMAIL -e TA_PASSWORD \
  leetkob-load:dev
# BASE_URL=http://web, TA_EMAIL=ta1@leetkob.test; secrets came from the shell, not the command line.
```

### Run 1 (exit 0, 2 min 43 s)

UTC start 2026-12-21T17:30:29.081Z, lab 7cf8937e-9a50-46b9-a0bf-8f8d944f5efb.

| Measure | Value |
| --- | --- |
| Students (distinct accounts) | 80 |
| Requests sent within the window | 80/80 (last sent at 9875 ms) |
| Submissions accepted (201, or 200 replay) | 80 |
| Responses by status | {"201":80} |
| Students who retried after 429 or 5xx | 0 |
| Final judge result (verdict) received | 80/80 |
| Checker finished (TA queue no longer "reviewing") | 80/80 |
| Verdicts | {"AC":80} |
| Created twice (duplicates) | 0 |
| Students whose count changed by other than 1 | 0 |
| New submissions in the lab (model-usage) | 80 |
| Submit → verdict p50 / p95 | 73077 ms / 136566 ms |
| Queue drained (first send → last verdict) | 152992 ms |
| Queue drained incl. checker (first send → last checked) | 153053 ms |
| Submissions sent to the model | 0 |
| Model calls / provider attempts | 0 / 0 (0 without price) |
| Cost of those calls (USD, attempts / calls) | 0 / 0 |
| Result | PASS |

```json
{
  "utcStart": "2026-12-21T17:30:29.081Z",
  "labId": "7cf8937e-9a50-46b9-a0bf-8f8d944f5efb",
  "students": 80,
  "windowMs": 10000,
  "sentInWindow": 80,
  "lastSendMs": 9875,
  "accepted": 80,
  "statuses": {
    "201": 80
  },
  "studentsRetried": 0,
  "judged": 80,
  "checked": 80,
  "verdicts": {
    "AC": 80
  },
  "duplicates": 0,
  "studentsNotExactlyOne": 0,
  "latestSubmissionMismatches": 0,
  "newSubmissions": 80,
  "p50Ms": 73077,
  "p95Ms": 136566,
  "judgeDrainMs": 152992,
  "checkerDrainMs": 153053,
  "submissionsSentToModel": 0,
  "modelCalls": 0,
  "modelCallCostUsd": 0,
  "modelAttempts": 0,
  "modelAttemptsWithoutPrice": 0,
  "modelAttemptCostUsd": 0,
  "pollIntervalMs": 1000,
  "failures": [],
  "passed": true
}
```

### Run 2 on the same lab (exit 0)

| Measure | Value |
| --- | --- |
| Students (distinct accounts) | 80 |
| Requests sent within the window | 80/80 (last sent at 9875 ms) |
| Submissions accepted (201, or 200 replay) | 80 |
| Responses by status | {"201":80} |
| Students who retried after 429 or 5xx | 0 |
| Final judge result (verdict) received | 80/80 |
| Checker finished (TA queue no longer "reviewing") | 80/80 |
| Verdicts | {"AC":80} |
| Created twice (duplicates) | 0 |
| Students whose count changed by other than 1 | 0 |
| New submissions in the lab (model-usage) | 80 |
| Submit → verdict p50 / p95 | 71501 ms / 134099 ms |
| Queue drained (first send → last verdict) | 150516 ms |
| Queue drained incl. checker (first send → last checked) | 150549 ms |
| Submissions sent to the model | 0 |
| Model calls / provider attempts | 0 / 0 (0 without price) |
| Cost of those calls (USD, attempts / calls) | 0 / 0 |
| Result | PASS |

Run 2 measured itself against a baseline taken before its window: each of the 80 students gained
exactly one submission, so the second run created no duplicate. Cross-check in the database after
both runs: 160 submissions in the lab, 80 students, exactly 2 per student, 160 finished judge jobs.

Latency is dominated by the queue: one judge worker grades the 80 submissions one after another
(about 1.9 s each), so p95 is close to the drain time. These are local results; the deployed run
with the real model is still to be done.


## Two grading slots and 80 code variants (T102 step 2, 22 Dec 2026)

Commits `4d6cc79` (judge worker with `JUDGE_CONCURRENCY`) and `dfe5c13` (each student sends a
different accepted variant), branch `feat/t102-judge-concurrency`. Same machine (WSL 2, Docker
Desktop, 4 CPUs) and the same Compose project `leetkob-t102` as above, still **`MODEL_OFF=1`**, so
the variants cannot change the model rows here; they matter on the deployment, where run 1 sent one
submission to the model and reused its verdict for the other 79 (same SHA-256 of the code).

Images rebuilt from `dfe5c13` with `LEETKOB_TAG=t102c` (`api`, `judge-worker`, `sandbox-proxy`,
and `leetkob-load:t102c`); `web` was restarted so nginx resolved the new `api` container. Same lab
`7cf8937e-9a50-46b9-a0bf-8f8d944f5efb` and the same 80 students; each run measures itself against
its own baseline.

```sh
LEETKOB_TAG=t102c JUDGE_CONCURRENCY=1 docker compose --env-file <stack env> -p leetkob-t102 \
  -f deploy/docker-compose.yml up -d api judge-worker sandbox-proxy    # control run
LEETKOB_TAG=t102c JUDGE_CONCURRENCY=2 docker compose --env-file <stack env> -p leetkob-t102 \
  -f deploy/docker-compose.yml up -d judge-worker                      # runs 1 and 2
docker run --rm --read-only --cap-drop ALL --security-opt no-new-privileges \
  --network leetkob-t102_default --env-file <stack env> \
  -e BASE_URL=http://web -e LAB_ID -e LOAD_CLASS_ID -e TA_EMAIL=ta1@leetkob.test \
  --entrypoint sh leetkob-load:t102c -c 'TA_PASSWORD="$SEED_TA_PASSWORD" exec node /app/run.mjs'
```

The worker log printed `event=judge_worker_started concurrency=1`, then `concurrency=2`.

| Measure | Before (step 1, runs 1 / 2) | Control, 1 slot | 2 slots, run 1 | 2 slots, run 2 |
| --- | --- | --- | --- | --- |
| Start (ICT, 22 Dec) | 00:30:29 / after run 1 | 09:20:39 | 09:26:23 | 09:29:10 |
| Code sent | 1 program for all 80 | 80 variants | 80 variants | 80 variants |
| Different variants / distinct SHA-256 | 1 / 1 | 80 / 80 | 80 / 80 | 80 / 80 |
| Accepted / verdicts | 80 / AC 80 | 80 / AC 80 | 80 / AC 80 | 80 / AC 80 |
| Duplicates, students not +1, latest mismatches | 0, 0, 0 | 0, 0, 0 | 0, 0, 0 | 0, 0, 0 |
| Submit → verdict p50 / p95 (s) | 73.1 / 136.6, 71.5 / 134.1 | 93.9 / 174.1 | 67.5 / 131.8 | 65.0 / 128.6 |
| **Drain, first send → last verdict (s)** | **153.0 / 150.5** | **192.6** | **149.2** | **142.0** |
| Drain incl. checker (s) | 153.1 / 150.5 | 195.8 | 152.4 | 145.5 |
| Result | PASS / PASS | PASS | PASS | PASS |

Database and worker log after the three runs (240 jobs enqueued after 02:20 UTC):

- `grading_ms` per job: 1 slot mean 2018 ms (p50 2009, max 2945); 2 slots mean 3143 ms (p50 3150,
  max 4243). All 240 jobs finished; `judge_infrastructure_failures` has 0 rows.
- Worker log, 2-slot runs: 160 `judge_claimed` events for 160 different submissions (each claimed
  once), 80 on thread `judge-1` and 80 on `judge-2`; 0 `judge_claim_lost`, 0 `judge_worker_retry`.

Reading: the control run on the same day was slower than the step 1 runs (192.6 s against about
152 s with the same single slot), so the fair comparison is with the control: two slots cut the
drain time by 23 % and 26 % (192.6 s → 149.2 s and 142.0 s), not by half. Each job took about 55 %
longer when two ran at once: compile (`g++ -O2`) and container start-up share the 4 CPUs and one
Docker daemon. The gain on the deployment depends on the VM's vCPUs and is not measured here.
