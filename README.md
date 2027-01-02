# LeetKOB

Monorepo:

- `backend/` — Spring Boot (Java 25, Maven wrapper)
- `checker/` — Python 3.12 (uv)
- `frontend/` — React + Vite + TypeScript (Node.js 22); UI from `docs/design-system/`

## Prerequisites

- JDK 25
- [uv](https://docs.astral.sh/uv/)
- Docker (backend tests start PostgreSQL via Testcontainers)
- make
- Node.js 22 (`frontend/.nvmrc`); run `cd frontend && npm ci` once before the checks

On Windows, use WSL and run everything from inside the WSL shell.

Select JDK 25 before running checks (`java -version` must report 25). On macOS,
select that installed JDK for the current shell; on Windows use the WSL toolchain.
Run `uv --version` and `docker info` to confirm uv and the Docker daemon are available.

The four checks need no real credentials or `.env`: Testcontainers supplies the
database and tests use a fake JWT signing key. `uv run --locked` creates the checker
environment from its lockfile. A first run needs network access for dependencies.

For running the application, copy `.env.example` to an untracked `.env` and fill it
privately. Spring Boot does not automatically load a shell `.env` file: export the
listed variables into the application process using your own launcher or IDE.
Never ask an agent to read that file. The model key is not needed for PA#02 tests.

## Checks

```sh
make lint
make format-check
make typecheck
make test
```

Add `SERVICES="backend checker"` (any of `backend`, `checker`, `frontend`) to check only some services.

## Continuous integration

`.github/workflows/ci.yml` runs on pull requests, pushes to `main`, and pushed
tags matching `pa*` (including `pa2`). It also supports manual runs.

The seven required checks are `lint`, `format-check`, `typecheck`, `test`, `sandbox`,
`eval`, and `secrets`. The first four execute the Makefile commands above with
JDK 25, Python 3.12, and uv 0.13.7. In a pull request they check only the services it
affects ([ADR 0004](docs/decisions/0004-affected-services.md)); every other run checks all. Backend tests start PostgreSQL through
Testcontainers using Docker on the runner. Contract tests added to the backend
test suite run with the other backend tests.

The `sandbox` job builds the judge sandbox image and runs the sandbox and worker restart
tests against real Docker containers when `sandbox/` or `backend/` is affected.

The `eval` job fails when the checker, run with the real model on `eval/dev` and `eval/own`,
misses a threshold; a pull request that does not touch the checker, the eval or the workflow,
or whose exact content already passed, does not call the model
([ADR 0003](docs/decisions/0003-eval-gate-cache.md)).

The `secrets` job checks out all branches and tags and runs Gitleaks 8.30.1 over
the full Git history. Its release archive is checksum-verified, findings are
redacted, and a detected secret fails the job. Only `eval` needs a model API key, kept in
repository secrets.

The `main` protection ruleset requires these seven checks. The workflow alone does not
configure branch protection.

## AI agent permissions

Agent rules are in `AGENTS.md`. Claude Code reads `.claude/settings.json`; Codex
reads `.codex/config.toml` and `.codex/rules/`.

Codex only loads the project-level `.codex/` files after you trust the project.
Every developer must do this once on their own machine: open the repository in
Codex and choose to trust the project when prompted (or mark it as `trusted`
under `[projects."<path to this repository>"]` in `~/.codex/config.toml`).
Without it, Codex ignores the permissions in this repository and falls back to
your personal defaults.

To check a command against the rules:

```sh
codex execpolicy check --rules .codex/rules/default.rules -- git push --force origin x
```

Run `python3 scripts/check-agent-permissions.py` for the reproducible command
matrix. See [permission coverage](docs/pa2/agent-permissions.md) for what is
runtime-enforced and what remains agent policy; prefix checks do not establish
interactive enforcement or universal secret-file isolation.

## PA#02 evidence

See [PA2.md](PA2.md) for the evidence links and remaining release-tag step.
The [PostgreSQL queue ADR](docs/decisions/0001-postgresql-judge-queue.md) records
T27. See the [internal judge contract](docs/contract/internal-judge.md) for the
queue, worker and recovery rules.

## PA#03 submission and judge

Build the trusted sandbox image on the Linux Docker daemon that the judge worker uses.
The daemon must provide cgroup v2 with CPU, memory, swap and PID accounting.

```sh
docker build -t leetkob-sandbox:pa3 sandbox
(cd backend && sh ./mvnw -B -ntp package)
java -jar backend/target/backend-0.0.1-SNAPSHOT.jar judge-worker
```

The HTTP API uses the same jar without the `judge-worker` argument. Run them as
separate processes against the same PostgreSQL database. The judge worker needs the
Docker CLI and permission to talk to its daemon. In a deployment, mount the Docker
socket only in the judge worker service. Its sandbox containers receive neither the
socket nor the service environment. `JUDGE_SANDBOX_IMAGE` can select a trusted image
already available to that daemon.
`JUDGE_CONCURRENCY` sets how many jobs one worker grades at the same time: 1 when unset,
at most 2 (the sandbox proxy serves two operations at once); `deploy/docker-compose.yml`
sets 2. Each slot claims its own job with `FOR UPDATE SKIP LOCKED`, and a job whose
worker dies is claimed again when its 60-second lease expires.

The `sandbox` job runs on PRs, `main`, and the `pa3` tag. Reproduce its sandbox
checks (nine minimums, 11 tests) and the worker restart test after building the image.

```sh
(cd backend && JUDGE_SANDBOX_TESTS=1 sh ./mvnw -B -ntp \
  -Dtest=DockerSandboxTest,JudgeWorkerRestartTest test)
```

Students select a lab from their class and see the latest submission in the
[student polling contract](docs/contract/get-student-judge-status.md). The frontend
needs the authenticated API routes on its origin or through the configured API base URL.
For the original trusted-sample baseline, see the
[Docker prototype timings](docs/decisions/0002-docker-judge-prototype.md).

The local receipt script runs a single-submission smoke check against the local API and
measures HTTP receipt latency. Set `LEETKOB_LOAD_TOKEN` to an enrolled student's valid
JWT and `LEETKOB_LAB_ID` to an open lab's UUID in your shell.

```sh
node scripts/submission-load.mjs --url http://127.0.0.1:8080 --lab "$LEETKOB_LAB_ID" --count 1 --concurrency 1
```

Each student can have at most one unfinished grading job (`queued` or `grading`) per lab
and at most five accepted submissions per lab in a rolling 60-second window (T128,
[submission contract](docs/contract/post-labs-submissions.md)). Every run generates a
fresh `Idempotency-Key`, so before re-running against the same student and lab, wait for
the previous submission to reach a terminal verdict (with a judge worker running) and
stay within the five-per-minute limit, or switch to another enrolled student account or
open lab; otherwise the API returns `429`.

For the formal T102 load run using `--pa5-load` with 80 distinct student accounts (one
submission per account), see the [T102 load test runbook](load/README.md).

## Checker command

One command reads a dataset folder (layout in [eval/dev/README.md](eval/dev/README.md)) and
writes one prediction line per (solution, constraint). It reads only each problem's
`statement.md` and `constraints.json`; there is no per-problem configuration. Ban-list
constraints ("Do not use" / "Do not call") go to the syntax-tree hard rules; semantic
constraints go to the Gemini judge (`checker/src/checker/model_judge.py`). Without
`GEMINI_API_KEY` and `GEMINI_MODEL` they are `unsure`.

```sh
cd checker && uv run leetkob-check --data ../eval/dev --out ../out/predictions.jsonl
```

Before a call, comments are replaced by spaces (line numbers stay the same) and 8-digit
student IDs and email addresses in string and character literals are masked, and an
identifier (variable, function, type, macro, label) that contains an 8-digit run is replaced
by a placeholder (`id_m1`, `id_m2`, ...; the same name always gets the same one). Numeric
constants such as `int x = 23120255;` are not changed. The model's evidence and reason are
mapped back to the original names before the evidence check and before anyone sees them, so
no placeholder reaches the TA or the student. An ID is also masked in `#pragma message`,
`#warning`, `#error` text, in the strings of a `#define`, and when it is written as adjacent
string literals (`"2312" "0255"`). Limits: a person's name inside an identifier cannot be
detected and is sent as written; an ID with dashes, spaces or underscores between its digits
(`"2312-0255"`, `s_2312_0255`) is not masked; a macro that builds an ID from two macros is
not followed. No solution id, file name or identity is sent.
The model answers JSON (`verdict`, `evidence`, `reason`; no deduction field), checked again
locally. Options: `--call-log <file>` writes one line per pair (hard rule or model call,
with response id, model, prompt, tokens, latency and a cost estimate at paid-tier prices
although calls run on the Free tier); `--concurrency N` (default 1); `--timeout S` (default
30); `--no-fallback` uses only `GEMINI_MODEL` (use it for dev-set runs that are committed).
`GEMINI_FALLBACK_MODELS` is a comma-separated list tried in order after a daily-quota 429;
other 429s are retried 3 times with backoff and then give `unsure`. `GEMINI_RPM` paces the
calls (default 15 per minute). `--deadline S` (default 1200) stops starting model calls after
S seconds: the remaining semantic pairs are `unsure` (call log: `decided_by: deadline`,
`unsure_cause: timeout`), the file still has every pair and the command exits 0.
`CHECK_COST_CAP_USD` (default 0.15) caps the estimated cost of one problem folder: once it is
reached no more model calls start for that folder and its remaining semantic pairs are
`unsure` (call log: `decided_by: cost_cap`, `unsure_cause: cost_cap`). The worker applies a
cap per lab instead, and `CHECKER_DAILY_COST_CAP_USD` (default 1.0) caps the estimated spend of
all labs together per UTC day (reason "daily cost cap reached"); see `docs/pa4/cost-cap.md`.

`MODEL_OFF=1` runs the hard rules only: semantic constraints are `unsure` and no network
client is imported or created. Docker image (dependencies are installed at build time, so
the run needs no network):

```sh
docker build -t leetkob-checker checker
docker run --rm --network none --memory 1g --pids-limit 256 -e MODEL_OFF=1 \
  -v "$PWD/eval/dev:/data:ro" -v "$PWD/out:/out" \
  leetkob-checker --data /data --out /out/predictions.jsonl
```

Score the file with the lecturer's scorer. Exit 0 means every threshold is met, 1 means a
threshold failed, 2 means the file is invalid:

```sh
node eval/dev/eval.mjs --data eval/dev --predictions out/predictions.jsonl
```

Our own cases live in `eval/own/` (same layout, new problems); score them with
`--data eval/own`. Never edit `eval/dev/`: it is a byte-for-byte copy of the lecturer's set.

### Held-out run (marking)

The marker runs the image on a held-out folder with the model on. Copy
[marking.env.example](marking.env.example) to `marking.env` (ignored by git) and fill in
`GEMINI_API_KEY`; the file also sets `GEMINI_MODEL`, `GEMINI_FALLBACK_MODELS` and
`GEMINI_RPM`.

```sh
docker build -t leetkob-checker checker
mkdir -p out
docker run --rm --memory 1g --pids-limit 256 --user "$(id -u):$(id -g)" --env-file marking.env   -e HTTPS_PROXY=http://<proxy>:<port>   -v "$PWD/<held-out>:/data:ro" -v "$PWD/out:/out"   leetkob-checker --data /data --out /out/predictions.jsonl --call-log /out/calls.jsonl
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
  write to a folder you own; `--user "$(id -u):$(id -g)"` makes the container write as you. The
  checker opens both output files before the first model call and exits with "cannot write ..."
  if it cannot, so a wrong folder permission costs no model calls.
- **Model host.** The only host the container needs is `generativelanguage.googleapis.com:443`
  (Gemini API, HTTPS). The client honours `HTTPS_PROXY`, so the container can sit on a network
  with no route out and reach the model only through a proxy that allows `CONNECT` to that
  host. Hard-rule pairs need no network at all.
- **Deadline.** The container is killed after 30 minutes, and a killed run writes no file.
  `--deadline` (default 1200 s) stops new model calls early enough that a call already in
  flight (at most 4 attempts of `--timeout` 30 s plus backoff, on up to two models: about
  270 s) still ends about 5 minutes before the kill, and the file is written: pairs not yet
  called become `unsure` instead of being lost.
- **Missing pairs.** The file has one line per (solution, constraint); a pair whose call fails,
  times out, is rate-limited or is cut by the deadline is `unsure`, never a deduction.
- **Key handling.** The entrypoint passes `GEMINI_API_KEY` to the checker command; with
  `MODEL_OFF=1` it removes it, so `--network none -e MODEL_OFF=1` (above) still runs the hard
  rules offline.

[scripts/marking-proxy-check.sh](scripts/marking-proxy-check.sh) reproduces this setup: an
`--internal` Docker network, a squid proxy that allows only `CONNECT
generativelanguage.googleapis.com:443`, and the image with `--env-file marking.env` and
`HTTPS_PROXY`, killed after 30 minutes. It first checks that direct connections fail and that
the proxy refuses other hosts. `--allow other.example.com --expect-blocked` checks the negative
case: every semantic pair is `unsure` and no call succeeds.

```sh
scripts/marking-proxy-check.sh eval/dev out/marking-dev -- --no-fallback
node eval/dev/eval.mjs --data eval/dev --predictions out/marking-dev/predictions.jsonl
```

The key file is `marking.env` by default. `--env-file FILE` (before `--`) uses another file
with the same variables, for example an untracked `dev.env` with the key of a separate project and
its own daily quota, so that development runs do not use up the marker's quota.

Measured on 2026-12-01 with this script and `--no-fallback`
([eval/runs/2026-12-01-marking-image/](eval/runs/2026-12-01-marking-image/), key from Google
project `leetkob-pa4-marking`, value not in the repository):

| Set | Pairs | Model calls | Run time | Estimated cost | `eval.mjs` |
| --- | --- | --- | --- | --- | --- |
| `eval/dev` | 102 | 47, all answered | 202 s | USD 0.022 | exit 0: 0 wrongful, recall 37/37, 0 unsure |
| `eval/own` | 14 | 5, all answered | 18 s | USD 0.0024 | exit 0: 0 wrongful, recall 8/8, 0 unsure |

Run time is the checker container only (proxy start and image build excluded); at
`GEMINI_RPM=15` it is mostly pacing (one call every 4 s). Cost uses the paid-tier prices
below (average 945 input and 78 output tokens per call). The `--network none -e MODEL_OFF=1`
run on `eval/dev` takes 1 s and makes no call (0 wrongful, 47 semantic pairs `unsure`). A
held-out set that would need more than 1200 s of calls (about 300 semantic pairs at 15 RPM)
ends with the rest `unsure`.

## Check worker

`leetkob-check-worker` turns AC submissions into findings. The judge inserts a `check_jobs`
row with every AC verdict; the worker claims the oldest job with `FOR UPDATE SKIP LOCKED`
and a lease, runs the same pipeline as the checker command (hard rules first, then the
Gemini judge, with limits turning into `unsure`), and in one transaction writes
`model_calls`, then `findings` (`ON CONFLICT DO NOTHING`, evidence with original lines),
then marks the job finished. A write is accepted only under the live lease, so a job that
is re-claimed after its lease expired still ends with one set of findings. Rules:
[internal judge contract](docs/contract/internal-judge.md) and
[PA3 data boundaries](docs/contract/pa3-boundaries.md).

It reads the backend's database settings: `DB_URL` in JDBC form
(`jdbc:postgresql://host:port/database`), `DB_USER`, `DB_PASSWORD`, plus the Gemini
variables. In the deployment the worker is the only service that receives `GEMINI_API_KEY`.

```sh
cd checker && uv run leetkob-check-worker            # poll every 2 s; --once handles one job
docker run --rm -e DB_URL -e DB_USER -e DB_PASSWORD -e GEMINI_API_KEY -e GEMINI_MODEL \
  leetkob-checker worker --lease-seconds 600
```

The first argument of the image picks the process: `worker` starts the worker; anything else
(or `check`) runs the checker command, which keeps `GEMINI_API_KEY` unless `MODEL_OFF=1`
(see [Held-out run](#held-out-run-marking)). Set `--lease-seconds` (default 600) longer than all model calls of one submission;
the worker does not renew its lease yet.

## Model and cost

The checker reviews accepted submissions against a lab's constraints with a Google
Gemini model. The model never decides a grade or a deduction; a TA reviews every proposal.

| Item | Value |
| --- | --- |
| Provider | Google Gemini API |
| Model in use | `gemini-3.5-flash-lite` (set with `GEMINI_MODEL`); `GEMINI_FALLBACK_MODELS` may list `gemini-3.1-flash-lite` for daily-quota fallback, but committed dev-set runs use `--no-fallback` |
| Key | `leetkob-pa02`, created on 2026-11-10 in Google AI Studio project `LeeTKOB` (`gen-lang-client-0403299997`). The holder keeps it in their private `GEMINI_API_KEY`; its value was not copied into this repo, logs or chat. CI and unit tests use no key. |
| Real cost | **USD 0.** The key's Google project has no billing account, so calls run on the Free tier and cannot be charged. Enabling billing needs a new team decision. |
| Cost cap per lab (G4) | Implemented. Worker: `max(0.05, 2 × students × constraints × 0.0005)` USD of estimated cost per lab, or the cap the TA set when creating the lab (0–10 USD, 0 = no model call); spend read from `checker_model_attempts` (a call without a price counts 0.0005), checked before every call including retries and the verification call. CLI: `CHECK_COST_CAP_USD` per problem folder, default 0.15. At the cap no call starts and the pair is `unsure` with cause `cost_cap`; the TA sees the spend and the cap. See [docs/pa4/cost-cap.md](docs/pa4/cost-cap.md) |

### Measured tokens and the cost of one lab

Measured on the committed dev-set run
[`eval/runs/2026-11-23-gemini-3.5-flash-lite/calls.jsonl`](eval/runs/2026-11-23-gemini-3.5-flash-lite/calls.jsonl):
47 model calls (one per semantic pair; ban-list pairs never call the model), average
**944.9 input tokens** and **74.6 output tokens** per call (output includes thinking tokens).

Paid-tier prices, used only as an estimate (USD per 1M tokens, Standard, input / output):
`gemini-3.5-flash-lite` 0.30 / 2.50 and `gemini-3.1-flash-lite` 0.25 / 1.50, from the
[Gemini API pricing page](https://ai.google.dev/gemini-api/docs/pricing) read on 2026-11-23.

Average estimated cost of one call = (944.9 × 0.30 + 74.6 × 2.50) / 1,000,000 = USD 0.00047
(mean of the logged `cost_usd`: USD 0.00046994).

One lab: 80 submissions × 2 semantic constraints (assumption) × USD 0.00046994
= 160 calls × USD 0.00046994 = **USD 0.075** at paid-tier prices. The real cost is USD 0
because the Free tier is used. 160 calls fit the 500-request daily quota of the key; at the
default 15 requests per minute they take about 11 minutes.

## Class management (T29)

Administrators can create classes and assign existing TA accounts; students join
with an invitation code. Class lists, details and rosters enforce class membership.
See the [class API contract](docs/contract/classes.md) for endpoints and role rules.
Account/password login and production JWT issuance remain T28; this feature uses
the existing JWT verifier and persisted account roles.

## Deployment runbook

One Linux VM runs everything with [deploy/docker-compose.yml](deploy/docker-compose.yml).
Only `caddy` publishes ports, 80 and 443: it gets a Let's Encrypt certificate for
`LEETKOB_DOMAIN`, redirects HTTP to HTTPS and proxies to `web` (nginx) over the private `edge`
network. `web` serves the frontend build and proxies `/api/` to the API on the same origin.
PostgreSQL (persistent volume `pgdata`), `web`, `api`, `judge-worker` and `checker-worker` have
no published port.

Deploy and roll back with one command each, from the clone on the VM:

```sh
git pull --ff-only && sh deploy/release.sh   # deploy the checked-out commit
sh deploy/release.sh rollback                # go back to the previous release
```

`release.sh` builds the images of the checked-out commit and tags them with its full SHA
(`leetkob-api:<sha>`, and the same for `judge-worker`, `sandbox-proxy`, `checker`, `web`), runs
`up -d` on that tag, then waits until `GET /api/version` reports the same SHA
([contract](docs/contract/get-version.md)); the page footer shows its first 7 characters. Only then
does it tag the images `latest` and record the release in `deploy/release.state` on the VM
(`current=` and `previous=`, not in Git; every run also appends a line to `deploy/release.log`).
`rollback` starts the `previous` tag without building, checks `/api/version` again and swaps the
two lines, so a second `rollback` returns to the release it left. It refuses when no previous
release is recorded. The first `release.sh` run keeps the images that ran before it as
`pre-release`; they predate `/api/version`, so a rollback to them only waits for the site to
answer. A rollback does not undo database migrations: Flyway skips migrations newer than the code,
so an older API starts on a newer schema, which works as long as no migration dropped or renamed
what the older code reads. Set `RELEASE_URL=https://tkob-leetkob.duckdns.org` to make the check go
through the public address with curl instead of asking nginx inside the `web` container.
`sh deploy/check-release.sh` tests the script with fake `docker` and `git` commands and expects
`PASS: release tags by commit, checks /api/version and rolls back to the previous tag`.

Where each environment's configuration lives (names only in Git, values never):

| Environment | Configuration | Values |
| --- | --- | --- |
| Production (the VM) | [deploy/docker-compose.yml](deploy/docker-compose.yml), [deploy/Caddyfile](deploy/Caddyfile), [deploy/nginx.conf](deploy/nginx.conf), [deploy/security-headers.conf](deploy/security-headers.conf) | `deploy/.env` on the VM only (`chmod 600`), names in [deploy/.env.example](deploy/.env.example); release tags in `deploy/release.state` |
| Development (one machine) | [backend/src/main/resources/application.properties](backend/src/main/resources/application.properties) (defaults), `VITE_API_BASE_URL` for the frontend | untracked `.env` exported by your launcher, names in [.env.example](.env.example) |
| Checks and CI | Testcontainers database, fake JWT key in the tests; workflows in `.github/workflows/` | GitHub Actions secrets `GEMINI_API_KEY`, `GEMINI_API_KEY_RELEASE` (names only) |
| Held-out marking run | [marking.env.example](marking.env.example) | untracked `marking.env` (see "Held-out run (marking)") |

| Service | Image | Receives |
| --- | --- | --- |
| `postgres` | `postgres:17-alpine` | `DB_USER`, `DB_PASSWORD` |
| `api` | `leetkob-api` (backend jar) | database, `JWT_SECRET` |
| `judge-worker` | `leetkob-judge-worker` (same backend jar), `judge-worker` | database and private sandbox proxy |
| `checker-worker` | `leetkob-checker`, `worker` | database, Gemini variables; the only service with `GEMINI_API_KEY` |
| `caddy` | `caddy:2.10.2-alpine` + [deploy/Caddyfile](deploy/Caddyfile) | `LEETKOB_DOMAIN`, optional `ACME_EMAIL`; volumes `caddy_data` (certificates) and `caddy_config` |
| `web` | `leetkob-web` (nginx + `frontend/dist`) | nothing |
| `seed` (profile `seed`) | `leetkob-api`, `seed` | database, `SEED_*_PASSWORD` |
| `sandbox` (profile `build`) | `leetkob-sandbox:pa3` from `sandbox/` | build only |
| `sandbox-proxy` | backend jar and Docker CLI | host Docker socket |
| `sandbox-check` (profile `check`) | JDK + backend sources | private sandbox proxy |

Each service lists its variables explicitly; none loads the whole `deploy/.env`.
Every answer carries `Strict-Transport-Security: max-age=31536000` (set by nginx, once). A browser
that has seen it over HTTPS refuses plain HTTP for a year, so the rollback of step 7 only works for
browsers that have not visited yet.

The login attempt limit counts the client address. Caddy replaces any `X-Forwarded-For` the
client sends with the client address; nginx trusts that header only from the `edge` subnet
(`172.29.250.0/28`, where caddy is the only other member) and forwards it to the API.
`sh deploy/check-client-ip.sh` proves it on a development machine with Docker: it runs the
real caddy, `nginx.conf` and networks with an echo server in place of the API and expects
`PASS: the API sees the client address; caddy's address and spoofed headers are ignored`. It
fails if the nginx `real_ip` lines are removed (the API then sees caddy's address). Do not run
it on the VM while the stack is up: the stack already owns the `edge` subnet.

nginx answers 404 for any path with a segment that starts with a dot (`/.env`, `/.git/config`)
instead of falling back to `index.html`. `sh deploy/check-dotfiles.sh` runs the real
`nginx.conf` in the nginx image with a stub page and expects
`PASS: dot paths get 404; client-side routes still get index.html`.

nginx also sends three security headers on every answer, including 404 and 502
(`deploy/security-headers.conf`): `Content-Security-Policy` (only `'self'` plus the Google Fonts
stylesheet and font files the page links and the hash of the one inline theme script;
`frame-ancestors 'none'`, no `'unsafe-inline'` or eval script),
`X-Content-Type-Options: nosniff` and `Referrer-Policy: strict-origin-when-cross-origin`.
`sh deploy/check-security-headers.sh` runs the real `nginx.conf` and header file in the nginx image
with a stub page, requests a route, the page, an asset, a 404 and a failing `/api/` request, and
expects `PASS: every answer carries CSP, nosniff and Referrer-Policy exactly once`. By hand on a
running stack: `curl -sI http://localhost/ | grep -i -E 'content-security|nosniff|referrer'`.
Adding another script, font or API origin to the frontend means adding it to the policy in the
same pull request; the browser console reports a blocked one as a CSP violation.

### 1. Set up the VM

Ubuntu 24.04 LTS, at least 2 vCPU and 4 GB RAM, inbound TCP 22, 80 and 443 open (on AWS, in
the instance's Security Group: add inbound rules for HTTP 80 and HTTPS 443 from `0.0.0.0/0`;
port 80 must stay open for the Let's Encrypt HTTP challenge and the redirect). Install Docker Engine
with the Compose plugin ([docs.docker.com/engine/install/ubuntu](https://docs.docker.com/engine/install/ubuntu/)),
then add your user to the `docker` group and log in again.

Choose the cloud region first: the Gemini API refuses calls from some locations. A VM in
Azure East Asia (Hong Kong) got `400 FAILED_PRECONDITION: User location is not supported for
the API use`, so every semantic constraint became `unsure`. The deployment now runs on AWS
EC2 in Singapore (`ap-southeast-1`), where the call succeeds. Whatever the provider, make the
model reachability check of step 3 before opening the site. Give the VM a fixed public address
(an AWS Elastic IP, for example): a dynamic address changes when the VM is stopped and
started, and the DNS name would then point nowhere. Ubuntu images on AWS use the user
`ubuntu` instead of `azureuser`.

The sandbox needs cgroup v2 with memory, CPU, PID **and swap** accounting. If
`memory.swap.max` is missing, `sandbox/supervise.py` returns an infrastructure error for every
submission, so no student gets a verdict.

```sh
stat -fc %T /sys/fs/cgroup                    # cgroup2fs
docker info --format 'cgroup={{.CgroupVersion}} swap={{.SwapLimit}}'   # cgroup=2 swap=true
ls /sys/fs/cgroup/system.slice/memory.swap.max
```

If one of them fails, add `systemd.unified_cgroup_hierarchy=1 swapaccount=1` to
`GRUB_CMDLINE_LINUX` in `/etc/default/grub`, run `sudo update-grub`, reboot and check again.

### 2. Configure and build

```sh
git clone https://github.com/tkob-team/LeeTKOB.git leetkob && cd leetkob
cp deploy/.env.example deploy/.env && chmod 600 deploy/.env
stat -c %g /var/run/docker.sock               # DOCKER_GID
openssl rand -base64 48                       # a JWT_SECRET
nano deploy/.env                              # LEETKOB_DOMAIN, ACME_EMAIL, DB_*, JWT_SECRET, DOCKER_GID, GEMINI_*
docker compose -f deploy/docker-compose.yml --profile build build
```

This first build tags the images `latest` (version `unknown`) so the check of step 3 can run;
step 4 builds again with the commit. `--profile build` builds the configured sandbox image (default `leetkob-sandbox:pa3`) from
`sandbox/` on the VM's existing daemon. The private proxy starts sandbox containers
and is the only service that mounts the daemon socket. It checks that the selected image
is available before the worker takes jobs.

### 3. Mandatory check before opening the site

Run the sandbox probes (`DockerSandboxTest` with `JUDGE_SANDBOX_TESTS=1`) through the VM's proxy on the existing daemon. Do not give the URL to anyone until it reports `Tests run: 25, Failures: 0, Errors: 0,
Skipped: 1`.

```sh
docker compose -f deploy/docker-compose.yml --profile check run --rm --build sandbox-check
```

Also check that the VM can reach the model. This runs one call with the `checker-worker`
variables and prints only the reply or Google's error, never the key. The command replaces
the image's entrypoint to run one Python call instead of the worker. Expect `OK: ok`; a `User location is not supported` error means the
region cannot be used.

```sh
docker compose -f deploy/docker-compose.yml run --rm --no-deps \
  --entrypoint /app/.venv/bin/python checker-worker -c '
import os
from google import genai
c = genai.Client(api_key=os.environ["GEMINI_API_KEY"])
r = c.models.generate_content(model=os.environ["GEMINI_MODEL"], contents="Reply with the single word: ok")
print("OK:", r.text)
'
```

### 4. Start and seed

```sh
sh deploy/release.sh
docker compose -f deploy/docker-compose.yml ps
read -rs SEED_ADMIN_PASSWORD; read -rs SEED_TA_PASSWORD; read -rs SEED_STUDENT_PASSWORD
export SEED_ADMIN_PASSWORD SEED_TA_PASSWORD SEED_STUDENT_PASSWORD
docker compose -f deploy/docker-compose.yml --profile seed run --rm seed
unset SEED_ADMIN_PASSWORD SEED_TA_PASSWORD SEED_STUDENT_PASSWORD
```

On the first `up -d`, `checker-worker` can start before the API has applied the Flyway
migrations and restart a few times with `relation "check_jobs" does not exist` in its log
(seen on both VMs, three restarts). It stays up once the API has finished; wait a minute and
check `docker compose -f deploy/docker-compose.yml ps` before testing.

The seed creates `admin@leetkob.test`, `ta1@leetkob.test`, `ta2@leetkob.test`,
`sv1@leetkob.test`, `sv2@leetkob.test`, the classes "Lớp thử nghiệm 1" (ta1, sv1, sv2) and
"Lớp thử nghiệm 2" (ta2), and no lab. Each password needs 12 characters to 72 bytes. A second
run creates nothing and keeps existing passwords (`accountsCreated=0 classesCreated=0`).

### 5. Update to a new version, or go back to the previous one

```sh
git pull --ff-only
sh deploy/release.sh
curl -s https://tkob-leetkob.duckdns.org/api/version   # {"commit":"<sha of HEAD>","builtAt":"..."}
```

The API applies new Flyway migrations at start. If `sandbox/` or `DockerSandbox` changed,
run the check of step 3 again. If the new release misbehaves, or `release.sh` stops with
`/api/version reports '…' instead of …`, go back to the previous release:

```sh
sh deploy/release.sh rollback
cat deploy/release.state                                # current= is the release now running
```

The recorded rollback drill is in [docs/pa5/rollback-check.md](docs/pa5/rollback-check.md).

When moving from the HTTP-only deployment to HTTPS (T109): open TCP 443 in the Security Group,
add `LEETKOB_DOMAIN=tkob-leetkob.duckdns.org` (and optionally `ACME_EMAIL`) to `deploy/.env`,
then run the commands above. `web` gives up port 80 and `caddy` takes 80 and 443; the
DNS name must already point at the VM. Check:

```sh
curl -sI http://tkob-leetkob.duckdns.org | head -3     # 308 Permanent Redirect to https://
curl -sI https://tkob-leetkob.duckdns.org | head -1    # HTTP/2 200
```

### 6. Logs and restarts

```sh
docker compose -f deploy/docker-compose.yml logs -f --tail=200 api judge-worker checker-worker
docker compose -f deploy/docker-compose.yml logs -f --tail=200 caddy   # certificate and access log
docker compose -f deploy/docker-compose.yml logs --tail=50 web         # client addresses as nginx sees them
docker compose -f deploy/docker-compose.yml restart judge-worker checker-worker
docker compose -f deploy/docker-compose.yml exec -T postgres sh -c 'pg_dump -U "$POSTGRES_USER" leetkob' > "backup-$(date +%F).sql"
```

A restarted worker leaves its job leased; another claim takes it after the lease expires
(60 s for the judge, `--lease-seconds 600` for the checker).

### 7. Go back to plain HTTP

If the certificate cannot be obtained or renewed (caddy log shows `obtaining certificate`
errors), serve HTTP only without changing the compose file: set
`LEETKOB_DOMAIN=http://tkob-leetkob.duckdns.org` in `deploy/.env` and run
`docker compose -f deploy/docker-compose.yml up -d caddy`. Caddy then listens on port 80 only,
with no redirect and no certificate. Undo by restoring the bare domain and running the same
command. Browsers that have already received HSTS over HTTPS stay on HTTPS for a year. Caddy's redirect is a `308
Permanent Redirect` that browsers cache: a browser that already followed it keeps going to
`https://` until its cache is cleared (or open the site in a private window). The frontend's
submission key works on HTTP since #39.

See the [private operations dashboard](deploy/OPERATIONS.md) and the
[Gemini region incident report](docs/incidents/2026-11-24-gemini-region.md).
