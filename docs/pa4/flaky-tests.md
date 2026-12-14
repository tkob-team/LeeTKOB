# Flaky tests: sandbox exit code 137 and the others

Written 2026-12-02. Commands and loops are in [scripts/sandbox-stress.sh](../../scripts/sandbox-stress.sh);
the numbers below come from those runs and from the CI logs named in the tables.

## A. What CI shows

`gh run list --workflow ci.yml -L 40` and the log of every failed `sandbox` job. All failures are
`DockerSandboxTest` with `IllegalState Sandbox infrastructure exit code: 137`, in the job
`sandbox` (`DockerSandboxTest,JudgeWorkerRestartTest`, `JUDGE_SANDBOX_TESTS=1`).

| Run | Event, branch | Commit | Test | Phase | Touches the sandbox? |
| --- | --- | --- | --- | --- | --- |
| 46726595457 | push `main` | `51e83d9` | `compileBudgetExhaustion…` | compile | no |
| 46776380270 | dispatch `main` | `76bfce2` | `memoryCapKills…` | run | no |
| 46777476826 | dispatch `main` | `76bfce2` | `compileBudgetExhaustion…` | compile | no |
| 46778546219 | dispatch `main` | `76bfce2` | `compileBudgetExhaustion…` | compile | no |
| 46784611949 | PR #91 (login lock) | `3b825fd` | `memoryCapKills…` | run | no |
| 46788648197 | push `main` | `fa4352c` | `compileBudgetExhaustion…` | compile | no |
| 46791737314 | PR `fix/t131-sandbox-compile-oom` | `a3b3aa9` | `memoryCapKills…` | run | yes |
| 46848517420, attempt 1 | PR #97 (docs only) | `8723748` | `memoryCapKills…` | run | no |
| 46872526862, attempt 1 | PR `fix/heldout-out-permission` | `8c28eb8` | `memoryCapKills…` | run | no |
| 48101557270, attempt 1 | PR #115 (docs only) | `6313019` | `memoryCapKills…` | run | no |
| 48356488261, attempt 1 | push `main` after PR #112 | `4ea8750` | `memoryCapKills…` | run | no |
| 48360732938, attempt 1 | push `main` after PR #116 | `ec091b8` | `memoryCapKills…` | run | no |

- Before the supervisor fix of `ba609ef` (about 02:05 UTC) 7 of 25 runs had a failed `sandbox` job
  (28%). The initial post-fix sample had 1 of 16 failures. The extended sample from 2 December through
  9 December had five failed first attempts in 40 runs. Every rerun passed, and the failures occurred on
  unrelated code, documentation, and main pushes.
- The compile-phase failures are the ones `a3b3aa9` handled (`decode(137, compiling)` is now `MEMORY`).
  What is left is the run phase: the test program allocates past the 64 MiB cgroup limit and the
  container's PID 1 (the supervisor, `supervise.py`) is SIGKILLed instead of reporting exit 12.
- The last two failures include the kernel log added by T141 and establish the cause described in
  section C.

## B. Reproducing it here

Local setup: Docker Desktop 29.9.3 on WSL2, kernel 6.6.87.2, cgroup v2, 4 CPUs, image built from `sandbox/`
of `main`. CI: `ubuntu-24.04` runner.

| Run | Result |
| --- | --- |
| run phase of the memory-cap program, idle, 30 runs | exit 12 (MEMORY) 30/30 |
| the same with 6 busy containers (`--cpus=1`), 60 runs | exit 12 60/60 |
| `DockerSandboxTest` + `DockerSandboxOutcomeTest` (Maven, as the CI job) 10 times with 6 busy containers | 10/10 green, 16 tests each |

Nothing failed, so the failure is not reproduced here and there is no "before and after" rate for a fix.

## C. The three hypotheses, on this machine

| | Question | Answer | Evidence |
| --- | --- | --- | --- |
| H1 | Does the OOM hook of `ba609ef` not apply? | **No**, it applies | `scripts/sandbox-stress.sh probe 1`: `program_oom_score_adj=1000 pid1_oom_score_adj=0` |
| H2 | Does a second OOM kill the supervisor after the program? | **Yes on CI** | [run 48356488261](https://github.com/tkob-team/LeeTKOB/actions/runs/48356488261/attempts/1) and [run 48360732938](https://github.com/tkob-team/LeeTKOB/actions/runs/48360732938/attempts/1) show the kernel killing `(program)` with `oom_score_adj:1000`, then killing PID 1 `(python3)` about 3 to 4 ms later in the same container cgroup. Local stress still shows only the first kill. |
| H3 | Is `memory.oom.group` set to 1? | **No** | the probe reads `memory.oom.group=0` |

H1 and H3 are local observations. H2 is established by two independent `ubuntu-24.04` runner failures.

## D. Run-phase exit 137 fix

T141 collected the evidence required before changing classification. `DockerSandbox` now keeps the
one-shot container after it stops, reads Docker's `State.OOMKilled`, and removes the container in a
`finally` block. [Docker defines this field](https://docs.docker.com/reference/api/engine/version/v1.57/schemas/ContainerState/)
as whether a process in the container was killed for running out of memory since that container was
started.

- Run phase exit 137 with `State.OOMKilled=true` is `MEMORY`.
- Run phase exit 137 without that independent Docker evidence remains an infrastructure failure.
- Compile phase exit 137 remains `MEMORY`, as before.
- Every stopped or interrupted sandbox container is explicitly removed after inspection.

The T141 failure-only diagnostics step is removed after capturing the two decisive logs. A stronger
future design would place the submitted program in a child cgroup so its limit cannot also kill the
supervisor. That changes cgroup ownership and deployment permissions and is not part of this fix.

## E. Other sources of flakiness

Found by simulating the environment. Fixed only where the cause is a test setup race; no assertion was
loosened.

| Where | Finding | Action |
| --- | --- | --- |
| `admin-routes.test.tsx` "signs an admin in…" | The page draws its heading before the effect that requests the list runs, and the test checked the request right after the heading. 2 failures in 90 runs under CPU load (1 of 30 with 12 busy loops, 1 of 60 with 16), the same assertion as the failed CI job of #95; 0 in 90 runs with 16 busy loops after the fix | **Fixed**: the same assertion inside `waitFor` |
| `ThemeToggle.test.tsx` "switches without a cross-fade…" | Depends on test order: an earlier test leaves `lk-theme-changing` on `<html>` for 250 ms of real time. With `--sequence.shuffle` 2 of 5 full runs failed and 8 of 12 seeds of that file; the default order hides it | **Fixed** in `src/test/setup.ts` (the class is removed after each test); 5 shuffled full runs and 12 seeds green |
| `busySubmissionHitsCpuBudgetBeforeWallTime` | The wall limit is 3 x the CPU limit. With 6 busy containers on 4 CPUs the outcome is CPU 8/8; with 12 it is WALL in 7 of 8; with 24 WALL 8/8. It fails only when the container gets less than a third of a CPU | Kept `wallMs = 3 * cpuMs` (`DockerSandbox.java` / `supervise.py`) and left the test unchanged so real wall-timeout behaviour stays strict. T141 captured `nproc` and `uptime` during diagnosis; the temporary diagnostics step is now removed. |
| Fixed dates in frontend tests | 21 test files hold 2026 or 2027 dates. With the clock set to 2026-12-03, 2027-06-01 and 2028-03-01 no test failed because of it (the one failure in that run, `SubmitJudgePage.retry-after`, fails the same with the clock at the real date: it sets its own fake timers) | none left to fix after the fixtures of #93 |
| Time zones | the suite passes with `TZ=UTC`, `Asia/Saigon` and `America/Los_Angeles` (489 tests) | none |
| Backend tests with `Instant.now()` or `Thread.sleep` | `SubmissionStatusContractTest` uses a token that expires in 2 s on purpose; `JudgeWorkerRestartTest` sleeps 600 ms to show that nothing happens (cannot fail by being slow); `JudgeQueueIntegrationTest` polls with a 3 s deadline. The other time columns use SQL `now()`. The backend suite was not run under load apart from the sandbox tests | Recorded |
| Checker | `pytest` 3 runs of 234 green. `test_model_limits.py::test_slow_model_is_unsure_timeout` asserts a real elapsed time under 0.9 s and fails only if the machine stalls for about 0.85 s. One run of a three-file subset ended with "30 passed, 29 errors" and was not reproduced in 18 later runs; its cause is unknown | Recorded |
