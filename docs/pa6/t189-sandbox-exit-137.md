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

## 4. Local heavy-load probe, 2027-01-02

Ran from [e9b491f](https://github.com/tkob-team/LeeTKOB/commit/e9b491fc7e0b9451eb6e35a4e7ea789ff4216805)
on Windows using Git Bash and Docker Desktop's local Linux engine. Docker Engine was 29.10.2,
x86_64, cgroup v2, with 4 vCPUs and 4,107,517,952 bytes of memory. The sandbox was built from this
checkout. Its image ID was
`sha256:12dd61bbbfdd1916999fb8ad778b42f018af4a991f7028eb5d4643438f305179`.
The Alpine load image digest was
`sha256:deacde40308b959536d03736c06b3d40e090189155a25fe244ec5c606cf9dc2e`.

```sh
docker build --tag leetkob-sandbox:t189-e9b491f sandbox
bash -n scripts/sandbox-stress.sh
MSYS_NO_PATHCONV=1 IMAGE=leetkob-sandbox:t189-e9b491f bash scripts/sandbox-stress.sh memory-inspect 1 0
MSYS_NO_PATHCONV=1 IMAGE=leetkob-sandbox:t189-e9b491f bash scripts/sandbox-stress.sh memory-inspect 60 12
```

The syntax check passed. The idle smoke returned exit 12 once. During the loaded run,
`docker ps` showed all 12 load containers running, including a snapshot while sandbox run 39 was
active. No stress containers remained after script cleanup. The captured console summary was:

```text
start=2027-01-02 12:20:38 +07:00
memory-inspect image=leetkob-sandbox:t189-e9b491f runs=60 busy_containers=12: exit12=60
exit=0 end=2027-01-02 12:23:14 +07:00
```

All 60 sandbox runs returned the supervisor's MEMORY exit code (12). There was no exit 137 to
inspect in this run, so no Docker `OOMKilled` timing samples were taken. The probe therefore
did not reproduce the timing hypothesis. It exercises the sandbox and Docker state probe;
the [PR #156 CI](https://github.com/tkob-team/LeeTKOB/actions/runs/51322199947) is the separate
evidence for the Java recheck behavior. The cause of the 2026-12-16 runner failure remains open.
This probe used local Docker only.
