# T191: a valid submission could keep the hard rules busy for ever

Found on 2027-01-01 while searching for wrongful deductions (T190). The code is fixed in the pull
request that adds this file. Nothing was tried on the VM.

## How to reproduce

Check out a commit before this pull request (`8971b30`) and check this file against any ban list:

```cpp
namespace app { namespace io { void out(int x) {} }  using namespace app::io; }
int main() { app::out(0); }
```

It compiles with `g++ -std=c++17`, and it needs no banned name. `check()` never returns and its
memory grows. On the fixed code, `tests/test_hard_rules_termination.py` runs the same source in a
child process that is killed after 20 seconds:

```sh
cd checker && uv run --locked pytest -q tests/test_hard_rules_termination.py
```

| Source | Size | Before | After |
| --- | --- | --- | --- |
| The file above (`_forwarded`) | 97 bytes | never ends: `app::out`, `app::io::out`, `app::io::io::out`, … are all new names, so the visited set never stops them | `pass` |
| The same with `namespace app::io { … }` | 97 bytes | never ends, same cause | `unsure` (step limit) |
| `#if A8`, where each macro repeats the one before it 60 times | 1.5 KB | no answer after 20 s; 60⁸ terms when written out | `unsure` (step limit), 2 s |
| A macro of 1,900 tokens used on every line | 64 KB | the process dies with signal 11 under a 3 GB memory limit | `unsure` (step limit), 0.5 s |

The last two were not in the T190 report. They were found by timing files of 64 KB, the largest
source the API accepts, that were written to be slow.

## The fix

- `_forwarded` no longer follows a using-directive for a name whose first part the namespace
  declares itself. This decides the common form correctly.
- `Steps` (`checker/src/checker/steps.py`) counts the work of `#if` conditions, of macro expansion
  and of `_forwarded`. At `MAX_STEPS` (500,000 for one check) the verdict is `unsure`, also when a
  banned name was already seen.
- `decide()` catches any exception of a hard rule. The pair becomes `unsure` with
  `hard rule failed: <type>` and the model is not called. The finding has source `guardrail`.

Checked against the 8,020 compiled programs of T190: three answers changed, all three were hangs.

## What it meant for the worker (read from the code, not tried)

- `CheckWorker.run_once` claims a job with a lease of 600 s (`--lease-seconds`), then grades it in
  the same thread. There is no heartbeat and no time limit around a hard rule. A source that never
  ends therefore stops the worker, and with one `checker-worker` container it stops every job.
- After 600 s the lease is over, but the busy worker does not look at the queue. A second worker,
  or the same one after a restart, claims the same job first, because the claim takes the oldest
  `enqueued_at`. It then stops on the same source. `check_jobs` has no counter of attempts, so
  nothing ends this.
- An exception or a crash was different: the process exited, `restart: unless-stopped` started it
  again, and it graded other jobs until the lease of the bad one expired. Then it exited again.
- No points were at risk: a job that does not finish writes no finding.
- Only a submission with the verdict AC gets a check job, so the source had to pass all tests.
  The namespace form above can be part of such a solution.
- `leetkob-check` writes its file at the end of the run. One such source would have left a
  held-out run without any prediction when the container was killed after 30 minutes; `--deadline`
  only stops model calls.

## Not checked

- The deployment: no job of this kind was submitted, and `check_jobs` was not searched for jobs
  that were claimed again and again.
- Slow sources that do end. On this machine, before this pull request, a 41 KB file with 700 nested
  namespaces took 86 s and a 48 KB file with 16,000 nested template brackets took 103 s. This
  pull request does not change that; the speed work is part of T190.
- A crash inside the native parser on other input. `decide()` cannot catch a signal.
