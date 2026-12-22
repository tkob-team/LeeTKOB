# T160 local Alloy verification

Date: 2026-12-22 ICT (UTC+07:00). Commit is in the T160 PR. Docker Desktop 29.10.2,
Grafana Alloy v1.23.0, JDK 25. No genuine credentials or Grafana Cloud endpoint used.

| Check | Result |
| --- | --- |
| `alloy validate deploy/alloy/config.alloy` with placeholder environment | Exit 0 |
| `docker compose --env-file <synthetic file> -f deploy/docker-compose.yml --profile observe config --quiet` | Exit 0 |
| `mvnw.cmd -B -ntp -DskipTests test-compile` | BUILD SUCCESS |
| `mvnw.cmd -B -ntp checkstyle:check spotless:check` | BUILD SUCCESS, zero violations |
| Alloy synthetic Docker JSON logs fed to `loki.echo` in a network-isolated container | PASS, exactly two permitted records |

The fixture included a receipt and a stored verdict for a synthetic UUID, each with a
sentinel message representing a student's personal data and a key. Three additional records
had an unknown event, another Compose project and the sandbox service. Only the following
reconstructed records were received by the echo output on 2026-12-22 03:51:57 ICT:

```json
{"time":"2026-12-21T20:49:57.1102428Z","level":"INFO","service":"api","event":"submission_queued","submission_id":"12345678-1234-1234-1234-123456789abc","grading_ms":12}
{"time":"2026-12-21T20:49:57.1102428Z","level":"INFO","service":"judge-worker","event":"judge_verdict_saved","submission_id":"12345678-1234-1234-1234-123456789abc","grading_ms":12}
```

The private fixture changed only the input path and sink to `loki.echo` and disabled the
start-at-end option to read the prewritten sample. Docker logs showed no sentinel in the
emitted entries and no record from excluded sources. This is local pipeline evidence.

## Remaining acceptance checks on the VM and Cloud

- Obtain the deployment operator's confirmation of the private environment and `release.sh`.
- Confirm Grafana Cloud receives API and operations metrics.
- Submit synthetic C++ code and search its UUID across API, judge and checker in Loki.
- Verify Viewer login, no secrets or student identifiers in exported data, and record sanitized
  screenshots under `docs/pa5/`. The local token is not used or exposed by this test.

> Note (2026-12-22): the deployment evidence (metrics, the logs and trace of one real submission,
> the SLO alert that fired and resolved) is in [PA5.md](../../PA5.md), sections 3 and 4. The Viewer
> login is still pending.

> Note (2026-12-22, 18:46–18:49 +07): the Viewer login was checked: a private browser window, sign-in
> without a code, role Viewer; the dashboard shows data, Loki returns 12 lines for `33e0c108-…`,
> Tempo shows the 16-span trace across 3 services, and the SLO alert history is readable. See
> [PA5.md](../../PA5.md), section 3.

## Cloud write-path smoke (2026-12-22 04:05:18 ICT)

A disposable Alloy v1.23.0 container received the private Grafana variables through the
untracked local env file. Only synthetic telemetry was sent, under `leetkob-local-probe`.
The probe used a fixture log, a single allowlisted process CPU metric, and a synthetic trace.
The collector reported:

| Signal | Counter / response | Result |
| --- | --- | --- |
| Loki | `loki_write_request_duration_seconds_count`, `status_code="204"` | 1 |
| Loki | `loki_write_sent_entries_total` | 1 |
| Prometheus | `prometheus_remote_storage_samples_total` | 1 |
| Prometheus | `prometheus_remote_storage_samples_failed_total` | 0 |
| Prometheus | `prometheus_remote_storage_samples_retried_total` | 0 |

Synthetic submission UUID: `876a1c7f-30b4-4694-bd3b-c1c0374794bc`.
The token never appears in the output. These counters prove cloud write-path connectivity
from the local fixture; the deployment log correlation and Viewer read access are pending.

> Note (2026-12-22): the deployment log correlation is in [PA5.md](../../PA5.md), section 3; Viewer
> read access is still pending.

> Note (2026-12-22, 18:46–18:49 +07): the Viewer login was checked: a private browser window, sign-in
> without a code, role Viewer; the dashboard shows data, Loki returns 12 lines for `33e0c108-…`,
> Tempo shows the 16-span trace across 3 services, and the SLO alert history is readable. See
> [PA5.md](../../PA5.md), section 3.

## Deployment follow-up, 2026-12-22

The deployment operator reported a completed submission at approximately 12:24 ICT on build
`661d012`. At follow-up the public `/api/version` returned that commit. Using the stack API,
Loki returned 12 events for submission `33e0c108-78b6-479e-9539-2f8d8ceb2ab1`, covering API,
judge worker, and checker worker. The [sanitized deployment evidence](t160-t161-deployment-telemetry-api.json)
contains those events and the matching Tempo trace. The Grafana folder grants Viewer View
permission as verified through the folder permissions API; actual marking account login and
Explore permissions still require acceptance by the dedicated user.
