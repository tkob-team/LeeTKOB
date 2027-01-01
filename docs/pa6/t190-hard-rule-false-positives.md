# T190: wrongful deductions of the ban-list hard rules

Measured on 2027-01-01. The hard rules decide a "Do not use" / "Do not call" constraint from the
C++ syntax tree, without the model. They took some of the student's own names for library names.

**What the numbers are not.** The programs below were generated to break the rules. They are not
student submissions, so the counts are not an error rate. We also do not know which cause the two
wrongful deductions in the PA#4 marking belong to: the marker's sources are not available to us.

## Before and after

Every program compiles with g++ and prints the expected output. Its label is proved by the symbol
table of the binary: `own` has no banned library symbol, `library` has one. The first set is the
one of the search (6,686 programs). The second has other random seeds and a larger overload grid
(1,334). Both were used while the rules were written. The third (506) was generated once, after
the last rule was written, and nothing was changed for it.

| Set | Label | Answer | Before | After |
| --- | --- | --- | --- | --- |
| First | own (4,355) | **violation: wrongful** | 1,242 | 0 |
| | | unsure | 71 | 137 |
| | | no answer (T191) | 1 | 0 |
| | library (2,291) | **pass: missed** | 789 | 11 |
| | | unsure | 2 | 10 |
| | | no answer (T191) | 1 | 0 |
| Second | own (478) | **violation: wrongful** | 15 | 0 |
| | | unsure | 4 | 3 |
| | library (806) | **pass: missed** | 480 | 38 |
| | | unsure | 1 | 17 |
| | | no answer (T191) | 1 | 0 |
| Third | own (142) | **violation: wrongful** | not run | 0 |
| | | unsure | not run | 4 |
| | library (361) | **pass: missed** | not run | 0 |

"Before" is the code on `main` (`8971b30`). Another 40, 50 and 3 programs of the three sets have
no provable label, such as an unused alias; they follow the decisions below.

The programs of `eval/dev` and `eval/own` with a ban list keep their result: recall 15/15 and 7/7,
no wrongful deduction, no `unsure`. No existing test, eval file or label was changed.

After each step, on the first set:

| Step | Wrongful | Missed |
| --- | --- | --- |
| Before | 1,242 | 789 |
| `#if` conditions | 1,177 | 788 |
| Macros | 1,169 | 752 |
| Scopes | 151 | 104 |
| Overloads and argument-dependent lookup | 2 | 25 |
| Labels below and the text of the constraint | 0 | 11 |

## Causes

- **Names were one set for the whole file.** `int& list`, a structured binding or a function
  pointer was not seen as a declaration; unnamed, inline and nested namespaces were not followed.
  The other way round, a variable `sort` in one function hid `std::sort` in all others. Now
  `scopes.py` finds the declaration that C++ finds.
- **A call without a prefix was always the library's** when no own function was visible. C++ also
  looks into the namespace of the arguments and at friend functions (`overloads.py`).
- **A wrapper hid the library call.** `void sort(vector<int>& v) { sort(v.begin(), v.end()); }`
  passed. The number and types of the arguments now show that the inner call is `std::sort`.
- **`#if`** did not read `201703L`, octal numbers, `?:`, bit operators or `__has_include`, so dead
  code counted and live code was dropped.
- **Macros** were judged by their definition, not at their use.
- **Advice in the constraint** counted as banned: "Use `new` instead" made `new` a violation.

## Decisions

| Source | Verdict |
| --- | --- |
| A macro that names a banned item and is never used | pass |
| An alias of a banned type that is never used | unsure |
| `do { … } while (0)` from a macro | unsure |
| `break` in a `switch` | unsure |
| An own `gcd` or `lcm`, where C++ picks `std::gcd` because the own one needs a conversion | unsure |
| `using my::sort;` and then `sort(…)` | unsure, as before |
| `l.sort()` when plain `sort` is banned | violation, as before |
| `do`-`while` when only `while` is banned | pass |
| A banned item that is no C++ identifier (`<algorithm>`) or a keyword the rules cannot find (`if`) | unsure, unless another banned name is used |
| Only a name that the constraint allows or recommends is used | unsure, with the name in the reason |
| The source needs more than 500,000 steps, or is nested too deeply | unsure |

`banned_names()` is unchanged. `constraint_text.py` only marks names that stand in an allowing or
recommending clause. An unclear text keeps its names banned, and a test checks that every name in
the ban lists of `eval/` stays banned.

## Speed

The API accepts at most 65,536 bytes of code. Times are for one check on the development machine;
"before" has the code of `main`, and sources that it did not finish were stopped. Where two
times are given, the second was taken while the test suites were running.

| Source (up to 64 KB) | Before | After |
| --- | --- | --- |
| Reference solutions joined to 64 KB | 0.23 s | 0.16–0.34 s |
| `a << b << c …` | over 540 s | 0.17 s |
| 16,000 nested template brackets | 103 s | 0.5 s |
| 700 nested namespaces with using-directives | 86 s | 0.2 s (unsure) |
| A macro that doubles on each line | 26 s | 0.5 s (unsure) |
| Nested lambdas | 15 s | 0.35 s |
| Only the word `sort` | 6.3 s | 0.3 s |
| Many own overloads of `sort`, each called | 0.27 s | 0.8–1.2 s (unsure) |
| `#if` with nested macros (1.5 KB), the slowest of 61 files | no answer | 1.4 s (unsure) |

The slowest of the 8,020 programs takes 0.03 s. The VM is a different machine and was not measured.

## What is still wrong or unknown

- The 49 missed programs: 48 are an own `gcd` whose parameter cannot take the argument at all, for
  example `gcd(vector<int>)` called with `abs(n)`, where the rules do not know the type of the
  argument. The other one is a fuzz program with three functions called `sort`. A type that is not
  known never makes a use the library's, so these errors go in the student's favour.
- 109 of the 140 `unsure` answers for own code are the `using my::sort` decision.
- `using my::sort;` where the file does not declare `my` is still a violation. Such a file does
  not compile, so it never reaches the checker.
- Advice is recognised in English only, by a list of words. "Do not declare `a` and use `b`" is
  read as advice to use `b`; the result is `unsure`, not a pass.
- `__GNUC__` is 14, the version in `sandbox/Dockerfile`. A test fails when the two differ.
- The new `unsure` reasons are shown in English in the review queue;
  `frontend/src/features/review-queue/review-queue.ts` translates only the older ones.
- The search scripts and their programs are not in the repository. Some of them import helpers of
  the old `hard_rules.py` and need the code before this change.
