# T102 load test runbook

Agree on a test window with the deployment operator (**only after `2026-12-09 22:00 ICT`** and after `T145` / PR `#112` is deployed so `load/RESULT.md` measures the lab-scoped `counted_submissions` CTE). Use an empty lab in a dedicated synthetic class and leave the lab open long enough for the load and judge queue drain.

## 1. Creating the dedicated class, 80 student accounts, and lab

Because self-registration and CSV roster import (`T147`–`T149`) are not implemented yet, create the dedicated class and seed its 80 student accounts explicitly before running `--pa5-load`:

1. Sign in as the seeded `ADMIN` account, create a dedicated synthetic class, assign a TA to it, and record `CLASS_UUID`.
2. On the VM (coordinate with the deployment operator), set `LOAD_SEED_CLASS_ID` and read a randomly generated seed secret of at least 32 characters without echo. Keep the secret outside Git and do not use a real account password. The one-shot `seed-load` job (`LoadAccountSeeder`) runs in one transaction to create 80 class-scoped `STUDENT` accounts (`load-<CLASS_UUID>-1@leetkob.test` through `load-<CLASS_UUID>-80@leetkob.test`) with deterministic HMAC-SHA256 passwords, enrolls all 80 in `class_members`, and verifies existing accounts on repeat runs:

```sh
export LOAD_SEED_CLASS_ID=CLASS_UUID
read -rs LOAD_SEED_SECRET
export LOAD_SEED_SECRET
docker compose -f deploy/docker-compose.yml --profile load run --rm seed-load
```

3. Sign in as that class's TA and create a fresh empty lab in the dedicated class with a test case matching `int main() { return 0; }` (`expectedOutput` empty or matching your configured fixture), and record `LAB_UUID`.

## 2. Rate limits and operational constraints (`#107`, `T128`, `T129`)

- **Lab creation limit (`#107`):** A TA can create at most **10 labs per hour** (in-memory per API instance, `429 + Retry-After`). Do not recreate more than 10 throwaway labs in one hour under the same TA.
- **Status streams (`#107`):** Each student keeps at most **3 open SSE streams**. `scripts/submission-load.mjs` does not open SSE streams; keep browser tabs closed for seeded accounts during the run.
- **Submission intake limit (`T128`):** Each student has at most **1 in-flight submission** and **5 submissions per minute per lab**. `--pa5-load` submits exactly 1 time per distinct student across 80 accounts; use a fresh lab (or wait for all previous jobs to finish and clear the 1-minute window) before rerunning.
- **Login lock (`T129`):** Failed logins lock at **5 failures per `(email, IP)`** and **20 failures per IP** per 15 minutes (`429 + Retry-After`). Successful sign-ins are not rate-limited, so double-check that `LOAD_SEED_SECRET` matches the VM before launching `--seed-class` to avoid locking `127.0.0.1` over the SSH tunnel.

## 3. Tunneling to private nginx and running `--pa5-load`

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
  --lab LAB_UUID --seed-class CLASS_UUID --receipt-manifest /tmp/leetkob-receipts.json > load/RESULT.md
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
