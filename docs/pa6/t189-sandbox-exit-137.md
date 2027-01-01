# T189 Sandbox exit 137 OOM recheck and state logging

Follow-up to [2026-12-09 sandbox exit 137 post-mortem](../postmortem/2026-12-09-sandbox-exit-137.md),
covering the single exit 137 failure observed after PR #117 on 2026-12-16
([run 49865996088](https://github.com/tkob-team/LeeTKOB/actions/runs/49865996088/job/153663360962)).

## 1. Context and proof boundary

On 2026-12-16, `DockerSandboxTest.memoryCapKillsAllocationAfterTheSubmissionReadsPagesBack` failed
with `Sandbox infrastructure exit code: 137` on code containing PR #117 (`26dd1b5`). The temporary
T141 kernel-log step had already been removed, so neither the kernel OOM lines nor the full
container state were captured.

**Hypothesis (not proven as the 2026-12-16 root cause):** `DockerSandbox` previously inspected
`State.OOMKilled` once immediately after the attached `docker run` process exited. Under heavy
host load, Docker could expose `OOMKilled=false` briefly before updating container state. Even if a
delayed flip is reproduced later, that only proves the mechanism can happen, not that it caused
the 2026-12-16 failure.

## 2. Changes

- `backend/src/main/java/com/leetkob/backend/judge/DockerSandbox.java`:
  - Preserves the invariant that run-phase exit 137 is classified as `MEMORY` only when Docker
    reports `State.OOMKilled=true`; otherwise it stays an infrastructure failure and is retried.
  - Parses six container-state fields from `docker inspect`: `Status`, `ExitCode`, `OOMKilled`,
    `StartedAt`, `FinishedAt`, and `Error`.
  - When run-phase exit 137 initially reads `OOMKilled=false`, rechecks up to 3 more times after
    50 ms, 100 ms, and 150 ms (4 attempts total). A delayed `OOMKilled=true` logs INFO event
    `sandbox_oom_delayed` and returns `MEMORY`.
  - When all 4 attempts still report `OOMKilled=false`, logs WARN event
    `sandbox_exit_137_without_oom` with container state fields (no student code, stdin/stdout, PII,
    or secrets) and throws `IllegalStateException` starting with
    `Sandbox infrastructure exit code: 137` plus the summarized state.
- `backend/src/test/java/com/leetkob/backend/judge/DockerSandboxOomInspectionTest.java`:
  - Covers state parsing (empty and non-empty `Error`, invalid field count, non-boolean
    `OOMKilled`), immediate `OOMKilled=true`, delayed `OOMKilled=true` on attempt 3, persistent
    `OOMKilled=false` after 4 attempts, and ensuring compile exit 137 / output-exceeded do not
    invoke inspection. Existing test files are unchanged.
- `scripts/sandbox-stress.sh`:
  - Adds `memory-inspect` mode that omits `--rm`, keeps unique container names, and on exit 137
    inspects the same six state fields at `0`, `0.05`, `0.1`, and `0.15` seconds before removing
    the container.

## 3. Verification

- Local (Windows, JDK 25, 2026-12-23 ICT):
  - `mvnw -B spotless:check checkstyle:check test -Dtest=DockerSandboxOutcomeTest,DockerSandboxOomInspectionTest`
  - `bash -n scripts/sandbox-stress.sh` passed in WSL.
- CI: GitHub Actions `sandbox`, `test-backend`, `lint`, `format-check`, `typecheck`, `secrets`,
  and `eval` checks run on this PR (`ubuntu-24.04` with live Docker).
- Not run locally: Docker Desktop was stopped on this Windows machine on 2026-12-23, so the
  heavy-load stress loop was not executed locally. To test reproduction on a Docker host with the
  sandbox image built:

```sh
scripts/sandbox-stress.sh memory-inspect 60 12
```

No production deployment was touched; PA#5 remains frozen until 2026-12-31.
