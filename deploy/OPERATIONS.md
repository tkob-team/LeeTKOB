# LeetKOB operations dashboard

Start the optional dashboard after database migrations have completed.

```sh
docker compose -f deploy/docker-compose.yml --profile observe up -d observability
ssh -L 9108:127.0.0.1:9108 operator@vm
```

Open http://127.0.0.1:9108/ locally. The VM binds the dashboard and metrics to loopback.
The sampler uses read-only transactions and refreshes every 30 seconds.

- Queue depth separates ready jobs from jobs with a live lease for both queues.
- Judge turnaround measures enqueue to stored verdict. The dashboard shows p95 over
  15 minutes. It also shows p95 wait before the first claim and p95 grading duration.
- Model p95 and estimated cost use individual provider attempts, including retries.
  The dashboard counts attempts without cost data separately. Historical jobs without
  timing or attempt rows contribute only to compatible metrics.
- Failure metrics show judge infrastructure errors and model timeouts.
- The PA#5 SLO ([PA5.md](../PA5.md), section 4) is at least 95% of eligible judge jobs with a
  verdict within 30 seconds over 15 minutes. Jobs older than 30 seconds are eligible. An eligible job still unfinished or
  finished late violates the SLO. Older unfinished jobs still count until resolved.
  An empty cohort means no data. A database outage means unknown.
  An active alert stays open during no data or a database outage. A fresh eligible
  sample meeting the SLO resolves it.
  Entering firing or resolving the alert emits a `judge_turnaround_slo` event to the service log.

Use a disposable database for an alert drill. Add one synthetic unfinished job enqueued more
than 30 seconds ago and confirm a firing event. Confirm recovery after resolving the
job and bringing the sample ratio back to 95% or more. Record the event timestamp, sample size and ratio.

The recorded T100 drill is in
[docs/operations/t100-alert-drill-2026-12-14.md](../docs/operations/t100-alert-drill-2026-12-14.md).

## Grafana Cloud (T160)

On the VM copy the names from `deploy/.env.example` into the existing private deployment
file. Set `COMPOSE_PROFILES=observe` and the seven `GRAFANA_CLOUD_*` variables. Use a
stack-scoped access policy with `logs:write`, `metrics:write` and `traces:write` only.
Then run the regular `sh deploy/release.sh`. The API management endpoint is on the internal
port 8081 and is not forwarded by the public proxy. Alloy scrapes that endpoint and the
observability service every 30 seconds.

The Docker JSON log driver attaches the Compose project and service as attributes. Alloy
reads the host's Docker log directory in read-only mode, without granting Docker API access.
It ships allowlisted structured events from the three application services and observability.
It reconstructs each outgoing entry from bounded fields and drops messages, code, exceptions,
and arbitrary metadata. Query Loki with `{job="leetkob"} | json | submission_id="<UUID>"`.
The log history begins when the collector first starts.

Create a separate grader account as Viewer through Grafana Cloud user management. Use an email
address controlled by the team for grading. After the invitation is accepted, grant that user the
fixed role `fixed:datasources:explorer` (Data sources > Explorer) to enable Explore without
changing the basic Viewer role. Ensure the `LeeTKOB PA5` folder grants View and the intended
Loki, Tempo and Prometheus data sources grant Query. Check the actual account can open Explore,
search one submission ID in Loki, open its trace in Tempo and view the dashboard/alert history.
Record its login instructions privately in `ACCESS.md`. The Viewer login check must be performed
with the dedicated account. See [Grafana Explore permissions](https://grafana.com/docs/grafana-cloud/learn-and-build/visualizations/explore/get-started-with-explore/).

## PA5 dashboard, traces, and SLO (T161)

Set `LEETKOB_OTLP_HTTP_ENDPOINT=http://alloy:4318/v1/traces` along with
`COMPOSE_PROFILES=observe` before the VM release. It stays on the internal Compose network.
The API uses the submission UUID without hyphens as the OTLP trace ID. The root span records
request receipt through acceptance; queue wait uses persisted enqueue/first-claim times; workers
add grading, compile/run, verdict persistence, constraint and model-attempt spans. Both exporters
use bounded asynchronous delivery and do not pass submission code, prompt text, email or keys.
For older records without a request span, new worker spans may appear as partial traces.

Import `deploy/grafana/pa5-dashboard.json` and select the stack's Prometheus datasource.
The panels include requests/s and 5xx percentage, submissions per minute, both queue depths
and oldest unfinished age, judge p95, model attempt count/latency/errors/timeouts,
unsure share, UTC daily spending versus the daily cap, maximum per-lab spent/cap,
the SLO ratio/target and judge infrastructure failures in the last 15 minutes. The cost series
follow the checker's estimated spend including
its conservative unknown-cost estimate. Do not report costs as a provider invoice.

Create the SLO alert under Alerts & IRM, or provision the JSON template in
`deploy/grafana/pa5-slo-alert.template.json` using the stack's Prometheus datasource and
folder UIDs. The rule measures the latest `leetkob_judge_slo_ratio_15m`, fires below 0.95,
and uses no-data/error states rather than claiming a breach with no sample. Evaluate every
30 seconds (or the shortest supported interval), without a pending period. Use the team's
notification contact point. The underlying SLO remains 95% of eligible submissions with a
stored verdict within 30 seconds, over the rolling 15-minute cohort. The local monitor already
emits firing/resolved transitions; see T100's controlled drill. Retain that SLO definition in PA5.md.

During the real T102 load test, capture the dashboard and the Grafana alert history and a matching
Loki `judge_turnaround_slo` event. Use synthetic test submissions only. If the alert never fires,
record that and perform a controlled SLO rehearsal on a test lab, preserving sandbox limits and
avoiding interference with marking or real students. Select a trace in Tempo with the hyphenless
UUID and verify the request, queue, sandbox, checker and model spans with duration and cost.
Finally validate the stack with the dedicated Viewer account and include the read-only access
in the untracked ACCESS.md.

For CLI provisioning of the Grafana dashboard and alert, create a temporary service account
with Editor access in the intended stack. Keep its token in a private local file outside the
repository. Run:

```sh
python deploy/grafana/provision.py --url https://<stack>.grafana.net --token-file <private-token-file>
```

If the stack contains multiple Prometheus data sources, pass the intended `--datasource-uid`.
The script creates or updates only the dedicated `leetkob-pa5` folder, dashboard and both PA5 rules.
The infrastructure failure rule in `deploy/grafana/pa5-infra-alert.template.json` fires when
`max(leetkob_judge_infrastructure_failures_15m{job="observability"})` exceeds zero.
It evaluates production database-recorded failures, not CI sandbox test failures.
The healthy evaluation and API configuration readback are recorded in
[docs/pa5/t162-infrastructure-monitoring-api.json](../docs/pa5/t162-infrastructure-monitoring-api.json).
The provisioner does not change contact points or notification policies or print the token. Revoke the
short-lived token once the dashboard and alert are configured.
