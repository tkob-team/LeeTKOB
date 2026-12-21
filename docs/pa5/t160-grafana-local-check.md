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
