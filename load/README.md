# T102 load test runbook

PA#5 criterion 4: 80 different student accounts each submit once to the same lab, all 80 within
10 seconds, through the public URL. The test is a container (`load/Dockerfile`, script
`load/run.mjs`, no dependencies) that needs no mount and no SSH tunnel: it only reaches the
network and reads the base URL and the credentials it needs from environment variables.

## 1. Prepare the class, the 80 accounts and the lab (once per run)

There is no self-registration, so the class and its accounts are created on purpose. Steps 1 and
3 run the same container (`docker build -t leetkob-load load` first); step 2 runs on the VM.

1. **Class and TA (`prepare`, part 1).** With the admin and TA credentials typed without echo:

   ```sh
   export BASE_URL=https://<domain> ADMIN_EMAIL=<admin email> TA_EMAIL=<ta email>
   read -rs ADMIN_PASSWORD; export ADMIN_PASSWORD
   read -rs TA_PASSWORD; export TA_PASSWORD
   docker run --rm --read-only --cap-drop ALL --security-opt no-new-privileges \
     -e BASE_URL -e ADMIN_EMAIL -e ADMIN_PASSWORD -e TA_EMAIL -e TA_PASSWORD \
     leetkob-load prepare
   unset ADMIN_PASSWORD
   ```

   The admin creates a new class named `load-<UTC date and time>` and assigns the TA; then the TA
   creates the lab (step 3, done by the same command). It prints only `CLASS_ID=…` and `LAB_ID=…`.
2. **80 students (on the VM).** Create the 80 students of that class with the one-shot `seed-load`
   job (`LoadAccountSeeder`). Choose a random seed secret of at least 32 characters, keep it outside
   Git, and type it without echo. Student `i` is `load-<CLASS_ID>-<i>@leetkob.test`; its password
   is `hex(HMAC-SHA256(secret, email))`, so the load container derives it from the same secret. A
   repeated run only checks the existing accounts.

   ```sh
   export LOAD_SEED_CLASS_ID=CLASS_ID
   read -rs LOAD_SEED_SECRET; export LOAD_SEED_SECRET
   docker compose -f deploy/docker-compose.yml --profile load run --rm seed-load
   unset LOAD_SEED_SECRET
   ```

3. **Lab (`prepare`, part 2).** The lab `prepare` creates has the body of
   `docker run --rm leetkob-load lab-json`: two tests that the program every student submits passes
   (a hand-written insertion sort) and a semantic constraint, so each accepted submission goes on
   to the checker and the model. It opens one hour before `prepare` runs and closes on
   **31 Jan 2027, 23:59 +07:00**, so the run can be repeated during marking; `prepare` refuses to
   run within an hour of that time. A TA may create at most 10 labs per hour.

## 2. Run

```sh
docker build -t leetkob-load load
export BASE_URL=https://<domain> LAB_ID=<lab uuid> LOAD_CLASS_ID=<class uuid> TA_EMAIL=<ta email>
read -rs LOAD_SEED_SECRET; export LOAD_SEED_SECRET
read -rs TA_PASSWORD; export TA_PASSWORD
docker run --rm --read-only --cap-drop ALL --security-opt no-new-privileges \
  -e BASE_URL -e LAB_ID -e LOAD_CLASS_ID -e LOAD_SEED_SECRET -e TA_EMAIL -e TA_PASSWORD \
  leetkob-load > load-report.md
unset LOAD_SEED_SECRET TA_PASSWORD
```

The report goes to `load-report.md` in the current folder, which Git ignores. `load/RESULT.md` is
written by hand: copy the numbers of each run from its report into it, so a new run never
overwrites the analysis.

`-e NAME` without a value passes the variable from the shell, so no secret appears in the
command line or the shell history (it is in the container's environment while it runs, and
`--rm` removes the container afterwards). The container runs as the `node` user and
prints no credential. Optional: `LOAD_STUDENTS` (default 80), `LOAD_WINDOW_SECONDS` (10),
`LOAD_DEADLINE_SECONDS` (840: the run ends and reports before the 15-minute stop),
`LOAD_POLL_SECONDS` (1).

What it does:

1. Signs in the TA and the 80 students before the timer starts.
2. Reads a baseline: the lab's model use (`GET /api/labs/{labId}/model-usage`,
   [contract](../docs/contract/get-lab-model-usage.md)) and each student's submissions in the TA
   review queue (`includeEarlier=true`), so a second run on the same lab is measured on its own.
3. Sends request `i` at `i × 10 s / 80` (the last at 9.875 s). Student `i` sends variant `i - 1`
   of the insertion sort (`sampleCode` in `run.mjs`): other names for the array, the key and the
   helper, and one of four layouts. The checker reuses a model verdict only for the same lab,
   constraint and SHA-256 of the exact code, so 80 different hashes mean 80 separate model
   decisions; the report counts the variants and hashes, and the run fails if two are equal.
   Each student uses one `Idempotency-Key` for all its attempts: a 429 is retried after
   `Retry-After`, a 5xx or a network error after 1 s, and a retry can only replay the first
   receipt, never add a submission.
4. Polls `GET /api/labs/{labId}/submissions/{id}` as each student until it has a verdict, then the
   TA queue until no submission of the run is still `reviewing` (the checker has finished).
5. Reconciles through the API: distinct receipt ids, each student's `latestSubmissionId` in
   `GET /api/student/labs`, each student's count in the queue (must grow by exactly 1) and the
   lab's submission total from `model-usage`.

The report is a Markdown table followed by the same numbers as JSON: accepted submissions,
submissions with a final verdict, responses by status, duplicates, submit-to-verdict p50/p95 (from
sending the request to the poll that saw the verdict, so up to one poll interval late), queue drain
time (first request to the last verdict, and to the last checker result), submissions sent to the
model, model calls and provider attempts, and their cost in USD. Exit code 0 means every check
passed, 1 a check failed, 2 the run could not start.

Latency and drain times are accurate to about ±1 s with the default `LOAD_POLL_SECONDS=1`: each is
taken when a poll sees the verdict (or the checker result), which can be up to one poll interval
(plus one polling round) after the server stored it.

## 3. Limits that apply during the run

- **Submission intake (`T128`):** one unfinished submission per student and 5 per minute per lab;
  the run sends one per student, and a 429 is retried after `Retry-After`.
- **Login lock (`T129`):** 5 failed sign-ins per `(email, IP)` and 20 per IP in 15 minutes. A wrong
  `LOAD_SEED_SECRET` fails 80 sign-ins, so the run stops at the first failure.
- **Lab creation (`#107`):** 10 labs per hour per TA.

Tests of the script: `node --test load/run.test.mjs` (Node 22 does not take the folder
`load/`; it reports "Cannot find module"). The test that compiles the 80 variants is skipped
when `g++` is missing.

---

# Earlier method (replaced): SSH tunnel and SQL audit

The section below is the PA#5 draft driver `scripts/submission-load.mjs`, which reached the
private nginx through an SSH tunnel and was reconciled with `load/audit.sql` on the VM. The
container above replaces it; this text is kept for the record of the November local runs in
`load/LOCAL-RESULT.md`.

Agree on a test window with the deployment operator (**only after `2026-12-09 22:00 ICT`** and after `T145` / PR `#112` is deployed so `load/RESULT.md` measures the lab-scoped `counted_submissions` CTE). Use an empty lab in a dedicated synthetic class and leave the lab open long enough for the load and judge queue drain.

### 1. Creating the dedicated class, 80 student accounts, and lab

Because self-registration and CSV roster import (`T147`–`T149`) are not implemented yet, create the dedicated class and seed its 80 student accounts explicitly before running `--pa5-load`:

> Note (2026-12-22): T148 is partly done: the admin can create one account at a time with
> `POST /admin/users` (PR #145). The 80 load accounts still need the seed below.

1. Sign in as the seeded `ADMIN` account, create a dedicated synthetic class, assign a TA to it, and record `CLASS_UUID`.
2. On the VM (coordinate with the deployment operator), set `LOAD_SEED_CLASS_ID` and read a randomly generated seed secret of at least 32 characters without echo. Keep the secret outside Git and do not use a real account password. The one-shot `seed-load` job (`LoadAccountSeeder`) runs in one transaction to create 80 class-scoped `STUDENT` accounts (`load-<CLASS_UUID>-1@leetkob.test` through `load-<CLASS_UUID>-80@leetkob.test`) with deterministic HMAC-SHA256 passwords, enrolls all 80 in `class_members`, and verifies existing accounts on repeat runs:

```sh
export LOAD_SEED_CLASS_ID=CLASS_UUID
read -rs LOAD_SEED_SECRET
export LOAD_SEED_SECRET
docker compose -f deploy/docker-compose.yml --profile load run --rm seed-load
```

3. Sign in as that class's TA and create a fresh empty lab in the dedicated class with a test case matching `int main() { return 0; }` (`expectedOutput` empty or matching your configured fixture), and record `LAB_UUID`.

### 2. Rate limits and operational constraints (`#107`, `T128`, `T129`)

- **Lab creation limit (`#107`):** A TA can create at most **10 labs per hour** (in-memory per API instance, `429 + Retry-After`). Do not recreate more than 10 throwaway labs in one hour under the same TA.
- **Status streams (`#107`):** Each student keeps at most **3 open SSE streams**. `scripts/submission-load.mjs` does not open SSE streams; keep browser tabs closed for seeded accounts during the run.
- **Submission intake limit (`T128`):** Each student has at most **1 in-flight submission** and **5 submissions per minute per lab**. `--pa5-load` submits exactly 1 time per distinct student across 80 accounts; use a fresh lab (or wait for all previous jobs to finish and clear the 1-minute window) before rerunning.
- **Login lock (`T129`):** Failed logins lock at **5 failures per `(email, IP)`** and **20 failures per IP** per 15 minutes (`429 + Retry-After`). Successful sign-ins are not rate-limited, so double-check that `LOAD_SEED_SECRET` matches the VM before launching `--seed-class` to avoid locking `127.0.0.1` over the SSH tunnel.

### 3. Tunneling to private nginx and running `--pa5-load`

On the VM, find the deployed nginx container address on the Compose default
network. The public ports belong to Caddy, so use the private nginx address for
this application load run.

```sh
WEB_CONTAINER=$(docker compose -f deploy/docker-compose.yml ps -q web)
docker inspect --format '{{range $name, $net := .NetworkSettings.Networks}}{{println $name $net.IPAddress}}{{end}}' "$WEB_CONTAINER"
```

On the operator machine, set WEB_IP to the address from the network ending in
_default (normally leetkob_default). Keep the tunnel open while the driver runs.
Use the same seed secret in the local environment. Login happens before the
timed workload. An operator can also omit --seed-class and provide one
short-lived student JWT per stdin line from a protected file.

```sh
WEB_IP=NGINX_IP_FROM_DEFAULT_NETWORK
ssh -N -L "127.0.0.1:18080:$WEB_IP:80" operator@vm
```

Record the private nginx route in the result. The receipt latency is for this route.

In a second terminal, choose a fresh path for the run manifest outside Git.

```sh
node scripts/submission-load.mjs --pa5-load --url http://127.0.0.1:18080 \
  --lab LAB_UUID --seed-class CLASS_UUID --receipt-manifest /tmp/leetkob-receipts.json > load-report.md
unset LOAD_SEED_SECRET
```

The driver launches eight requests each second for ten seconds. It verifies 80 distinct
HTTP 201 receipts, matching student and lab IDs, and a server receipt timestamp span under
ten seconds. The report includes API receipt p95 and aggregate outcomes. The separate receipt
manifest contains submission IDs, student IDs and server receipt timestamps. It contains
no credentials. Keep the exact manifest for the reconciliation. A failed run with an
empty or failed manifest cannot pass reconciliation.

After the queue drains, run the reconciliation query from the checkout on the VM.
Copy the manifest to a protected path on the VM through the existing operator SSH
connection. Use the same lab UUID and append the result to the report.

```sh
LAB_ID=LAB_UUID
MANIFEST=/tmp/leetkob-receipts.json
docker compose -f deploy/docker-compose.yml exec -T postgres sh -c \
  'exec psql -X -v ON_ERROR_STOP=1 -v "lab_id=$1" -v "manifest_json=$2" -U "$POSTGRES_USER" leetkob' \
  audit "$LAB_ID" "$(cat "$MANIFEST")" < load/audit.sql
```

Record submissions, unique students, jobs, terminal verdicts, measured grading samples
and grading p95. The SQL reports pass only if the 80 manifest receipts match the persisted submissions
for that lab, each has a job and terminal verdict, and there are no extra submissions.
Complete grading latency evidence also requires 80 grading duration samples from the
observability migration V5. On earlier schemas the audit still reconciles results and
reports grading p95 as unavailable. Use a fresh lab for each measured run.
Unset the seed secret on the VM and retain synthetic records until the operator signs
off on the evidence.
