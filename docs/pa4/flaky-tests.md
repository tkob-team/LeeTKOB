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

- Before the supervisor fix of `ba609ef` (about 02:05 UTC) 7 of 25 runs had a failed `sandbox` job
  (28%); from then on 1 of 16 (6%): the first attempt of #97, a docs-only pull request. Rerunning the job
  made it pass each time. The failure is therefore independent of what a pull request changes.
- The compile-phase failures are the ones `a3b3aa9` handled (`decode(137, compiling)` is now `MEMORY`).
  What is left is the run phase: the test program allocates past the 64 MiB cgroup limit and the
  container's PID 1 (the supervisor, `supervise.py`) is SIGKILLed instead of reporting exit 12.
- The CI logs do not say who sent the SIGKILL; the runner's kernel log is not printed.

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
| H2 | Does a second OOM kill the supervisor after the program? | **Not seen** | the kernel log of the Docker VM (`docker run --rm --privileged --pid=host alpine dmesg`, because `sudo dmesg` asks for a password) holds 54 "Killed process" lines of the stress runs, every one `(program)` with `oom_score_adj:1000`, none `python3`; `memory.events` inside the container reads `oom_kill 0` before the program starts |
| H3 | Is `memory.oom.group` set to 1? | **No** | the probe reads `memory.oom.group=0` |

These answers are for the local kernel and Docker. They say nothing about the CI runner, where the failure
happens.

## D. Why the sandbox code is not changed

The brief allowed a change only if C showed evidence. It did not, so `supervise.py`, `DockerSandbox` and
`DockerSandboxOutcomeTest` are untouched. Two reasons not to guess:

- Reading the cgroup files once and with `os.pread` (fewer allocations while the cgroup is at its limit)
  could make a second OOM less likely, but nothing here shows that a second OOM is the cause.
- Treating exit 137 of the run phase as `MEMORY` would also turn a real infrastructure kill of the
  supervisor into a verdict for the student, and would need the `decode(137, false)` assertion changed.

What would settle it: on the next failure, the runner's `sudo dmesg | grep -E "oom|Killed process"` (is it
`python3` that was killed, right after `program`?), `docker version`, `uname -r`, `memory.events`,
and the output of `scripts/sandbox-stress.sh probe 1` on the runner. These are now printed by the
`if: failure()` diagnostics step of the `sandbox` job in `.github/workflows/ci.yml` (alongside
`nproc` and `uptime` for CPU contention checks).

## E. Other sources of flakiness

Found by simulating the environment. Fixed only where the cause is a test setup race; no assertion was
loosened.

| Where | Finding | Action |
| --- | --- | --- |
| `admin-routes.test.tsx` "signs an admin in…" | The page draws its heading before the effect that requests the list runs, and the test checked the request right after the heading. 2 failures in 90 runs under CPU load (1 of 30 with 12 busy loops, 1 of 60 with 16), the same assertion as the failed CI job of #95; 0 in 90 runs with 16 busy loops after the fix | **Fixed**: the same assertion inside `waitFor` |
| `ThemeToggle.test.tsx` "switches without a cross-fade…" | Depends on test order: an earlier test leaves `lk-theme-changing` on `<html>` for 250 ms of real time. With `--sequence.shuffle` 2 of 5 full runs failed and 8 of 12 seeds of that file; the default order hides it | **Fixed** in `src/test/setup.ts` (the class is removed after each test); 5 shuffled full runs and 12 seeds green |
| `busySubmissionHitsCpuBudgetBeforeWallTime` | The wall limit is 3 x the CPU limit. With 6 busy containers on 4 CPUs the outcome is CPU 8/8; with 12 it is WALL in 7 of 8; with 24 WALL 8/8. It fails only when the container gets less than a third of a CPU | Kept `wallMs = 3 * cpuMs` (`DockerSandbox.java` / `supervise.py`) and left the test unchanged so real wall-timeout behaviour stays strict; `nproc` and `uptime` in the `if: failure()` diagnostics step flag CPU contention on the runner |
| Fixed dates in frontend tests | 21 test files hold 2026 or 2027 dates. With the clock set to 2026-12-03, 2027-06-01 and 2028-03-01 no test failed because of it (the one failure in that run, `SubmitJudgePage.retry-after`, fails the same with the clock at the real date: it sets its own fake timers) | none left to fix after the fixtures of #93 |
| Time zones | the suite passes with `TZ=UTC`, `Asia/Saigon` and `America/Los_Angeles` (489 tests) | none |
| Backend tests with `Instant.now()` or `Thread.sleep` | `SubmissionStatusContractTest` uses a token that expires in 2 s on purpose; `JudgeWorkerRestartTest` sleeps 600 ms to show that nothing happens (cannot fail by being slow); `JudgeQueueIntegrationTest` polls with a 3 s deadline. The other time columns use SQL `now()`. The backend suite was not run under load apart from the sandbox tests | Recorded |
| Checker | `pytest` 3 runs of 234 green. `test_model_limits.py::test_slow_model_is_unsure_timeout` asserts a real elapsed time under 0.9 s and fails only if the machine stalls for about 0.85 s. One run of a three-file subset ended with "30 passed, 29 errors" and was not reproduced in 18 later runs; its cause is unknown | Recorded |
