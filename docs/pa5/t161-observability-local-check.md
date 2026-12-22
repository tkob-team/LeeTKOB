# T161 PA5 tracing dashboard and SLO evidence

Date: 2026-12-22 ICT (UTC+07:00). Local verification against synthetic data and the team's
real Grafana Cloud write endpoints. No student identities or prompt text used.

## Local results

| Check | Result |
| --- | --- |
| Java `SubmissionSpanTest` | 1 pass; trace ID, root/child IDs, duration and allowlisted attribute checked |
| Backend submission, judge queue, worker, limit cause and span tests | 61 tests, 0 failures/errors/skips |
| Python OTLP + worker tests | 34 passed; deterministic trace parent IDs, model cost and input exclusion, SQL dashboards |
| Alloy `validate` | Exit 0 |
| Compose `config --quiet` with synthetic env | Exit 0 |
| SLO log fixture through Alloy | Both firing and resolved retained, arbitrary message excluded |
| Dashboard and alert JSON parsing | Pass |

The checker dashboard fixture used one submission, a job waiting 70 seconds, one unsure and
one pass finding, and a synthetic $0.05 model attempt with $0.50 daily cap. The test asserts
throughput, age, unsure share, spend and cap. The T100 drill already observed the real local
monitor transition from firing to resolved. Its [record](../operations/t100-alert-drill-2026-12-14.md)
is the source for that earlier experiment.

## Live Grafana Cloud synthetic connection proof

At 2026-12-22 04:05:18 ICT a disposable Alloy instance exported a synthetic trace with ID
`876a1c7f30b44694bd3bc1c0374794bc` (submission UUID `876a1c7f-30b4-4694-bd3b-c1c0374794bc`).
The receiver returned HTTP 200 and `otelcol_exporter_sent_spans_total` reported 1. The same
probe reported Loki HTTP 204, one sent log entry, one Prometheus sample, zero failed/retried
Prometheus samples and zero exporter error logs. See [T160 proof](t160-grafana-local-check.md).
The probe changed the Docker log input to a synthetic file and used a single allowlisted
process CPU sample. The Cloud credentials were provided via the untracked local env file.

An initial probe failed to start because the Alloy binary rejected the nested basic-auth config
and the fixture scrape interval was shorter than the default timeout. Using the credential
syntax from the stack's Tempo configuration and a 15-second fixture scrape interval corrected it.
The production scrape interval is 30 seconds. The synthetic connection test establishes egress;
it does not prove that a real submission's complete trace is queryable in the deployed stack.

## Deployment acceptance handoff

Hiep will deploy the reviewed changes with `COMPOSE_PROFILES=observe`, the seven Cloud settings,
and `LEETKOB_OTLP_HTTP_ENDPOINT=http://alloy:4318/v1/traces`. The dashboard and rule already
exist on the team stack; use the links in Cloud evidence below.

Use a dedicated Viewer login and note a synthetic submission UUID. In Loki query
`{job="leetkob"} | json | submission_id="<UUID>"`; in Tempo search the UUID without hyphens.
Verify each stage, including model attempt model and cost, in the real trace. Run the T102 load
scenario with the real model, observe the dashboard, and match an actual Grafana alert firing
or recovery in Alert History with the SLO transition event. Record timestamps, screenshots,
notification evidence and links under `docs/pa5/`. The deployment trace, Viewer login, VM load/alert corroboration and actual model spend remain
pending this operator check. The real Cloud dashboard and local controlled alert history are verified.

> Note (2026-12-22): the deployment trace, the load and alert on the VM and the real model spend are
> in [PA5.md](../../PA5.md), sections 3 and 4, and [load/RESULT.md](../../load/RESULT.md). The Viewer
> login is still pending.

> Note (2026-12-22, 18:46–18:49 +07): the Viewer login was checked: a private browser window, sign-in
> without a code, role Viewer; the dashboard shows data, Loki returns 12 lines for `33e0c108-…`,
> Tempo shows the 16-span trace across 3 services, and the SLO alert history is readable. See
> [PA5.md](../../PA5.md), section 3.

### Distributed trace exporter proof (2026-12-22 04:12:20 ICT)

A temporary Java harness used the compiled `SubmissionSpan` implementation for six spans:
request acceptance, measured queue wait, judge grading, sandbox compile/run, and verdict
persistence. A Python harness used the actual checker `step` and `model_attempt` functions for
six more spans: checker grading, constraint, hard rule, semantic analysis, model attempt, and
finding persistence. Both used the same synthetic submission UUID and a fixed synthetic model
cost, without calling a model. They sent OTLP to the local Alloy receiver using the real Cloud
Tempo exporter. `otelcol_exporter_sent_spans_total` reached **12**. Synthetic distributed trace
ID (search in Tempo): `0bcc1683df0545749640e188d0e78051`.

This exercises the trace encoding and actual export paths across the Java and Python components;
production queue and model integration still need the operator's real submission walkthrough.

## Grafana dashboard and real Cloud alert history (2026-12-22 ICT)

API provisioning read back 12 dashboard panels from the live stack and the SLO rule with
query `leetkob_judge_slo_ratio_15m`, condition C and no pending period. An isolated local
PostgreSQL fixture loaded the real schema and ran the current `checker.operations.Monitor`.
One synthetic judge job was queued 60 seconds earlier, then was completed within 10 seconds
of its enqueue timestamp in the controlled fixture. Alloy scraped the actual monitor and
forwarded its structured SLO transition logs to the real Cloud stack with the local-drill label.

| Evidence | UTC | ICT |
| --- | --- | --- |
| Monitor SLO ratio 0.0, firing | 2026-12-21 21:18:18 | 2026-12-22 04:18:18 |
| Grafana alert Normal -> Alerting | 2026-12-21 21:19:10 | 2026-12-22 04:19:10 |
| Monitor SLO ratio 1.0, resolved | 2026-12-21 21:19:33 | 2026-12-22 04:19:33 |
| Grafana alert Alerting -> Normal | 2026-12-21 21:20:10 | 2026-12-22 04:20:10 |

The [sanitized API evidence](t161-grafana-api-evidence.json) contains the read-back dashboard
panel titles, rule query, two Grafana Alert History transitions and values, matching Loki events,
and the 12 spans read back from Tempo. This directly proves a real alert fired and recovered
in Grafana Cloud during a controlled local drill. The test database, collector and isolated
Docker network were removed after recovery. The deployment operator should still capture the
actual VM trace and coordinated load-run dashboard screenshot for PA5.

- Dashboard: https://fondmoss2861.grafana.net/d/leetkob-pa5-ops/leetkob-pa5-operations
- Alert: https://fondmoss2861.grafana.net/alerting/grafana/leetkob-pa5-judge-slo/view
- Synthetic 12-span trace ID: `0bcc1683df0545749640e188d0e78051`

The dashboard was initially created but alert provisioning returned HTTP 403 before the folder
permissions synchronized. Reading the folder permissions and retrying the same API operation
succeeded. No changes were made to notification policies or contact points.

## Deployment follow-up, 2026-12-22

The [deployment telemetry API readback](t160-t161-deployment-telemetry-api.json) covers the
submission identified by Lê Tấn Hiệp on build `661d012`. Grafana Cloud returned 12 structured
Loki events and 16 Tempo spans. Two model attempts were recorded: a 1,136 ms `server_error`,
and a successful 4,557 ms attempt with recorded estimated cost USD 0.000326. The trace includes
request acceptance, queue wait, sandbox compile and two runs, saved verdict, hard rule, semantic
review and persisted findings. These counts are API observations with only allowlisted metadata.
T102's load-run dashboard capture and Viewer account acceptance are still required.

> Note (2026-12-22, 18:46–18:49 +07): the Viewer login was checked: a private browser window, sign-in
> without a code, role Viewer; the dashboard shows data, Loki returns 12 lines for `33e0c108-…`,
> Tempo shows the 16-span trace across 3 services, and the SLO alert history is readable. See
> [PA5.md](../../PA5.md), section 3.

T162 added the 13th dashboard panel and separate infrastructure-failure alert. The
[Grafana configuration and healthy evaluation readback](t162-infrastructure-monitoring-api.json)
verified the new alert with the production metric at zero. The existing turnaround SLO rule
remains in place.
