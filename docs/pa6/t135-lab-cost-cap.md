# T135: a TA sets the model cost cap of a lab (G4)

Rules: [docs/pa4/cost-cap.md](../pa4/cost-cap.md). API:
[lab-authoring 1.1.0](../contract/lab-authoring.md). Migration: `V11__lab_cost_cap.sql` adds the
nullable `labs.cost_cap_usd` and its 0–10 check, nothing else. V11 is the number used; the comment
in V9 that reserves V8 for this task is out of date, and V8 does not exist.

## How to show G4

These steps follow the code and its tests. Hiep walked through them on the deployment on 2027-01-02;
see [Result on the deployment](#result-on-the-deployment).

1. As the TA, open "Tạo lab". Give the lab one ban-list constraint (for example
   ``Do not call a library sort function: `std::sort`.``) and one semantic constraint (for example
   "Sort with a merge sort you wrote yourself."). Set "Hạn mức chi phí model (USD)" to `0`.
2. As a student, submit a solution that passes every test and calls `std::sort`.
3. As the TA, open the review queue once the submission is checked. The ban-list constraint is a
   `violation` decided by the hard rule. The semantic one is `unsure` with "Lab đã chạm hạn mức
   chi phí, chưa soát bằng model", and the top of the page counts it under "mục chưa soát vì hạn
   mức chi phí".
4. To show a cap that is reached by spending, create a second lab with the cap `0.0001`. One call
   costs about USD 0.00047 (README, "Measured tokens"), so the first semantic constraint starts one
   call and every later call of the lab is refused. The stored reason is
   `lab cost cap reached: <spent> / 0.0001 USD spent; not reviewed by the model`.
5. A lab with the field left empty, graded at the same time, still uses the model.

## Result on the deployment

Walked through by Hiep in the UI on 2027-01-02, 15:38–15:48 (+07), on commit `12a4507`. Each lab got
the same file, `eval/dev/solutions/sort-merge/s04.cpp`, and each submission was AC, 7/7 tests. C1 is
the ban-list constraint, C2 the semantic one.

| Cap | Lab | Submission | C1 | C2 | Screenshots |
| --- | --- | --- | --- | --- | --- |
| `0` | `46e0aba8-2117-4879-956c-2608c203f47a` | `4719ab3b` | `violation` (hard rule) | `unsure` (cost cap) | [form](t135-g4/01-form-cap-0.png), [queue](t135-g4/02-queue-cap-0.png) |
| empty | `f58ae12c-4af9-4ebd-8909-491559153326` | `b810f6a0` | `violation` (hard rule) | `violation` (model) | [queue](t135-g4/03-queue-no-cap.png) |
| `0.0001` | `2e9b1593-ed2f-4d17-8825-1b2889621333` | `d7ab86dc` | `violation` (hard rule) | `unsure`, 0.0005 / 0.0001 USD spent | [form](t135-g4/04-form-cap-low.png), [queue](t135-g4/05-queue-cap-low.png) |

In the third lab the cap worked and the label was wrong. The first call reported a violation, and the
cap refused the second call, which verifies it. The stored reason is `violation not confirmed: lab
cost cap reached: 0.0005 / 0.0001 USD spent; not reviewed by the model`, with cause `model`, so the
page showed "Mô hình trả lời unsure" and did not count the finding under "mục chưa soát vì hạn mức
chi phí". T196 fixes the label, the count and the text of the reason in the frontend. The fix has
not been checked on the deployment.

## Checks for the deployment

Run on 2027-01-01, 15:19–15:22 UTC (22:19–22:22 +07), in WSL on a throwaway `postgres:17-alpine`,
not on the VM. Both API versions ran as the packaged jar, both checkers as the image of
`checker/Dockerfile`, with `MODEL_OFF=1` and no model key.

### Does release `pa5` (`67103f2`) run on schema V11? Yes

| Step on schema V11 | Result |
| --- | --- |
| Start the `pa5` API | Starts. Flyway: `Successfully validated 10 migrations`, then `Schema "public" has a version (11) that is newer than the latest available migration (10) !` and `No migration necessary` |
| Sign in as TA and student, `GET /classes` | 200 |
| `POST /classes/{classId}/labs` | 201; `cost_cap_usd` of the new lab is null |
| `GET /labs/{labId}` of a lab whose cap is 0, as TA and as student; lab list | 200 |
| `POST /labs/{labId}/submissions` | 201 |
| `pa5` checker worker, one job | `completed`, both findings written |
| `pa5` operations page, `/metrics` | 200 |
| `ERROR` lines in the API log | 0 |

Two effects of a rollback to `pa5`:

- Its worker does not read the column, so a lab with its own cap goes back to the formula. A lab
  capped at 0 can call the model again until the newer release is back.
- Its API answers 400 to a `POST` that carries `costCapUsd` (unknown field). The `pa5` page never
  sends it; a page of the newer release still open in a browser can.

Not run: the `pa5` judge worker (it needs the sandbox) and a rollback with `release.sh` itself.

### What if the new checker starts before V11 is applied? Jobs wait up to 10 minutes

`release.sh` starts every service with one `up -d`. In `docker-compose.yml`, `checker-worker` waits
only for a healthy `postgres`, not for the API, and the API is what applies V11. So the new worker
can run on schema V10. It claims a job and commits the lease (600 s) before it reads `labs`.

Measured with eight waiting jobs on schema V10, starting the new API and the new worker
(`--restart unless-stopped`, `--lease-seconds 600`) together:

| What | Result |
| --- | --- |
| Time from start to V11 applied | about 9 s on this machine |
| Worker on V10 | claims a job, fails with `UndefinedColumn: column "cost_cap_usd" does not exist`, exits, is restarted by Docker and claims the **next** job |
| Before V11 | 5 restarts, 5 jobs claimed and not graded |
| After V11, no action taken | the worker stays up and graded the other 3 jobs at once |
| The 5 claimed jobs | no finding, leased for up to 587 s more when read |
| After their leases were expired by hand | all 5 graded; 8 of 8 finished, one finding per constraint |
| New operations page on V10 | `/metrics` answers 503 `Database sample unavailable`, and 200 after V11 |

Nothing is lost or graded twice. A job caught in this window is graded about 10 minutes late, and
only jobs waiting in `check_jobs` during the start are caught. `release.sh` does not notice it: it
checks `/api/version` only.

For the deployment:

- Deploy when no check job is waiting:
  `select count(*) from check_jobs where finished_at is null;` returns 0.
- If some were caught, wait 10 minutes, or expire their leases once the API is up and the worker
  has stopped restarting (this is the statement used in the check above; it also releases a job
  that is being graded at that moment, which is then graded again):
  `update check_jobs set lease_expires_at = now() - interval '1 second' where finished_at is null;`

The window on the VM was not measured.
