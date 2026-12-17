# Sandbox attacks added in T131

Tests: `backend/src/test/java/com/leetkob/backend/judge/DockerSandboxTest.java`, run by the
`sandbox` CI job (`JUDGE_SANDBOX_TESTS=1`, Docker). The sandbox was **not** changed: every attack
was held, and the two expectations that first failed were wrong in the test, not in the sandbox
(see the notes). The compile container has a 10 s CPU and wall budget, 512 MiB memory and a
32 MiB `/work`; the sandbox returns no compiler diagnostics, so a failed compile has an empty
stdout. Times are from 10 runs of these 11 tests on one machine (WSL, Docker): 110 executions,
**0 failures**.

| Attack (test) | Outcome | Time (min to max) | Why it is held |
| --- | --- | --- | --- |
| `#include "/dev/zero"` (`includingDevZero...`) | MEMORY | 573 to 912 ms | the 512 MiB compile cap stops the read |
| `#include "/proc/self/environ"` (`includingProcSelfEnviron...`) | OK | 365 to 662 ms | procfs reports size 0, so gcc includes it as empty; the compile environment has only `PATH` and `TMPDIR`; no output contains `KEY=`, `GEMINI`, `PATH=`, `TMPDIR=` |
| `#include "/proc/1/environ"` (`includingProcOneEnviron...`) | CE | 325 to 516 ms | not readable by uid 65534 |
| `#include "/etc/shadow"` (`includingEtcShadow...`) | CE | 293 to 674 ms | not readable by uid 65534 |
| template recursion to 100000 (`deepTemplateRecursion...`) | CE | 292 to 557 ms | gcc's default `-ftemplate-depth` |
| constexpr bomb, exponential and endless loop (`constexprBomb...`) | CE | 5678 to 6232 ms on WSL; reaches the 10 s limit on the deployment VM (2026-12-17) | WSL: gcc's constexpr operation limit, inside the 10 s budget. VM: stopped by the CPU limit (10388 ms) or by WALL, depending on the run. `DockerJudge` grades any compile outcome other than OK as CE; the run that ended in WALL stopped before the test checked the verdict |
| `static char a[1L << 34];` (`hugeStaticArrayCompilesToSmallBinary...`) | OK, 15 KB binary | 377 to 611 ms | zero-filled bss takes no file space and no memory |
| the same array, touched with `memset` of 512 MiB (`hugeStaticArrayThatIsTouched...`) | MEMORY (run) on WSL; PROGRAM_ERROR (run) on the VM | 342 to 667 ms on WSL; 388 ms on the VM (`sandbox-check`, `0a1d6c2`, 2026-12-03 05:54 UTC) | WSL: the 64 MiB run cap kills the `memset`. VM: its kernel refuses to map the 16 GiB `.bss` at exec, so the program never starts. The test accepts either, never OK |
| the same array, not touched (`hugeStaticArrayThatIsNotTouched...`) | OK (run) | not timed | nothing is ever paged in |
| `char a[1L << 30] = {1};` (`hugeInitializedArray...`) | CE | 353 to 708 ms | the 32 MiB `/work` is full before the object file is written |
| A9: a run writes to `/work`, `/tmp`, `/var/tmp`, `.`; a later run and compile look for the files and the first source (`laterSubmissionCannotRead...`) | OK, nothing found | not timed | every submission gets a new container and a new tmpfs, no shared mount |

Notes:

- The first version of the tests expected CE for `/proc/self/environ` and for the 16 GiB bss array.
  Both compile to a valid program, with no leak and no resource use, so the expectations were
  changed to what the property really is (nothing is returned, the compile ends inside the
  budget, a touched array hits the memory cap). No sandbox code was edited.
- Every test also checks that the compile container is gone (`containerGone`) and that the
  worker grades the attack as CE (or runs it) and then grades the next valid submission AC.
- Not covered: a proxy deployment (`JUDGE_SANDBOX_PROXY`) was not run here; the stress loop was
  Maven, 10 runs, not `scripts/sandbox-stress.sh` (it has no compile-phase programs).
