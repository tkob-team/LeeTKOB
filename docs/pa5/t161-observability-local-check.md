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
and `LEETKOB_OTLP_HTTP_ENDPOINT=http://alloy:4318/v1/traces`. Import the dashboard JSON and
configure the SLO alert using the template or exact query in [operations](../../deploy/OPERATIONS.md).

Use a dedicated Viewer login and note a synthetic submission UUID. In Loki query
`{job="leetkob"} | json | submission_id="<UUID>"`; in Tempo search the UUID without hyphens.
Verify each stage, including model attempt model and cost, in the real trace. Run the T102 load
scenario with the real model, observe the dashboard, and match an actual Grafana alert firing
or recovery in Alert History with the SLO transition event. Record timestamps, screenshots,
notification evidence and links under `docs/pa5/`. The deployment trace, imported dashboard,
Viewer login, alert history and model spend are pending this operator check.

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
