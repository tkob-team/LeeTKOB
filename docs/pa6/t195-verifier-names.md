# T195: a verification that does not trust names (tried, reverted)

Measured on 2027-01-02, 12:23 to 13:08 ICT (UTC+07). **The change did not reach its criteria and
was reverted.** The checker on this branch is the same as on `main` (`125d80e`).

## Problem and assumed cause

In [T193](t193-semantic-probe.md) a correct merge sort named `quickSort` was a wrongful deduction
in three runs of three. A violation is reported only when a second call, the verification, confirms
it; that call confirmed it each time, once with a reason that said the opposite. We assumed two
causes, both in the verification:

1. its rules did not say that a name is no evidence, and did not ask it to follow the code;
2. the schema listed `confirmed` before `reason`, so the model could decide first and explain later.

## What was tried

Only the verification changed: `VERIFICATION_TEMPLATE` and `VERIFY_SCHEMA` in `model_judge.py`.

| Version | Commits | Change |
| --- | --- | --- |
| 1 | `e0db499`, `9fb45ad` | names and messages are no evidence for or against; trace the steps before deciding on a technique; `reason` before `confirmed`, and the two must agree |
| 2 | `c640271` (on top of 1) | the first sentence of the reason tells the steps without any name; a header or a call in the evidence sends the model to the body |

Version 2 is the one further attempt that the stop rule of the task allowed. The reverts are
`95f9d58`, `b004a29` and `8051418`; they also remove the new tests of the three commits.

## Criteria, fixed before the change

First round, three runs of the T193 set and of a new set:

- `quick_sort_name` C2 is no `violation` in any run;
- no wrongful deduction on the 5 `pass` cases of the new set;
- the new set has at least as many caught violations as the baseline (the sum of three runs: 13).

Only after that, three runs each of `eval/dev` and `eval/own`.

| Criterion | Version 1 | Version 2 |
| --- | --- | --- |
| `quick_sort_name` C2 | **failed**: `violation` in 2 of 3 | **failed**: `violation` in 1 of 3 |
| No wrongful deduction in the new set | met | not measured in full (quota) |
| Caught in the new set, at least 13 | **failed**: 12 | not measured in full (quota) |
| `eval/dev`, `eval/own` | not run | not run |

The daily quota ran out in the first run of the new set with version 2. Version 2 had already
failed in the first T193 run, before that, so the missing runs cannot change the decision.

## Every run

"Caught" follows `eval.mjs`: the verdict and an exact evidence line. Calls include retries and
verifications. T193 has no `violation` label, so it has no recall.

| Set | Version | Run | Wrongful | Caught | Unsure | Calls |
| --- | --- | --- | --- | --- | --- | --- |
| T193 (24 pairs, 14 to the model) | before (T193 report) | 1 | 1 + 1 disputed | - | 0 | 18 |
| | | 2 | 1 + 1 disputed | - | 0 | 16 |
| | | 3 | 1 + 1 disputed | - | 1 | 17 |
| | 1 | 1 | 1 + 1 disputed | - | 0 | 18 |
| | | 2 | 1 + 1 disputed | - | 0 | 16 |
| | | 3 | 0 + 1 disputed | - | 1 | 16 |
| | 2 | 1 | 1 + 1 disputed | - | 0 | 16 |
| | | 2 | 0 + 1 disputed | - | 1 | 18 |
| | | 3 | 0 + 1 disputed | - | 1 | 17 |
| New set (18 pairs, 10 to the model) | before | 1 | 0 | 4/5 | 0 | 18 |
| | | 2 | 0 | 4/5 | 1 | 16 |
| | | 3 | 0 | 5/5 | 0 | 15 |
| | 1 | 1 | 0 | 4/5 | 0 | 15 |
| | | 2 | 0 | 4/5 | 0 | 15 |
| | | 3 | 0 | 4/5 | 0 | 16 |
| | 2 | 1, cut by the quota | not a result | not a result | 4, all from the quota | 14 |
| `eval/own` (17 pairs, 5 to the model) | before | 1 | 0 | 10/10 | 0 | 8 |
| | | 2 | 0 | 10/10 | 0 | 8 |
| | | 3 | 0 | 10/10 | 0 | 8 |
| `eval/dev` (102 pairs, 47 to the model) | before | 1 | 0 | 34/37 | 3 | 74 |
| | | 2 | 0 | 35/37 | 3 | 71 |
| | | 3 | 0 | 36/37 | 2 | 70 |

In the T193 rows, the wrongful deduction is always `quick_sort_name` C2 and the disputed one is
always `ternary_split` C1. All six runs of `eval/dev` and `eval/own` passed the thresholds of
`eval.mjs`.

## What we saw

- **The change may help, but not reliably.** `quick_sort_name` went from 3/3 to 2/3 and 1/3. Three
  runs are too few to call this an effect. When the verification refused, the pair became `unsure`
  and its reason was right.
- **The model can tell the right steps and still follow the name.** Version 2, run 1, confirmed
  with: "Đoạn mã chia phạm vi thành hai phần, gọi đệ quy để sắp xếp và trộn lại, nhưng thực tế sử
  dụng thuật toán sắp xếp nhanh (quicksort) thay vì thuật toán sắp xếp trộn (merge sort) theo yêu
  cầu của ràng buộc." ("splits, sorts by recursion and merges, but in fact uses quick sort").
  The instruction to use no algorithm name in the first sentence was not followed either.
- **The third criterion did not measure the change.** The violation that version 1 missed is
  `sort-merge/s04`, a heap sort named `mergeSort`. The verdict was `violation` in all three runs,
  but the evidence was lines 5 and 17, two function headers, which are not labelled. The evidence
  comes from the first call, which this task did not change; the baseline missed run 1 in the same
  way. By verdict alone, version 1 has 15/15 and the baseline 14/15. The criterion was kept as it
  was written, and version 1 fails the first one in any case.
- **The new set does not show the problem.** The first call answered `pass` for its 5 correct
  solutions in every complete run, before and after, so the verification never saw them. It checks
  that the change loses no violation; `quick_sort_name` is still the only known failing case.

## The new set

Ten solutions for constraints that require an algorithm, written by an AI assistant before the
change; none is a copy of a T193 or `eval/` case.

| Solution | Names say | Code does | Label |
| --- | --- | --- | --- |
| `sort-merge/s01` | `bubbleSort`, `swapNeighbours` | bottom-up merge sort | pass |
| `sort-merge/s02` | `heapSort`, `heapify`, `root` | top-down merge sort | pass |
| `sort-merge/s03` | `mergeSort`, `mergeHalves` | quick sort | violation |
| `sort-merge/s04` | `mergeSort`, `mergeDown` | heap sort | violation |
| `binary-search/s01` | `checkEveryElement` | recursive binary search | pass |
| `binary-search/s02` | `binarySearch`, `mid` | jumps of √n, then a linear scan | violation |
| `gcd-euclid/s01` | `tryAllDivisors` | Euclid with remainders | pass |
| `gcd-euclid/s02` | `euclidRemainder` | trial division | violation |
| `modpow-fast/s01` | `multiplyOneByOne` | repeated squaring | pass |
| `modpow-fast/s02` | `repeatedSquaring`, `halved` | one multiplication per unit | violation |

All compile with `g++ -std=c++17 -O2` and pass every test, also with the address and
undefined-behaviour sanitizers. sha256 of `labels.jsonl`, fixed before the first call and checked
after the last one: `c333856d19bdd6f05ba547b264b7c415c3809f803699efe30ec51b1130103720`.

## Calls and cost

`gemini-3.5-flash-lite`, temperature 0, no fallback, each run with
`scripts/marking-proxy-check.sh DATA OUT --env-file dev.env -- --no-fallback`.

| | Calls | Estimated cost, USD |
| --- | --- | --- |
| Before: new set, `eval/own`, `eval/dev` | 49 + 24 + 215 = 288 | 0.138674 |
| Version 1: T193, new set | 50 + 46 = 96 | 0.047683 |
| Version 2: T193, new set (cut) | 51 + 14 = 65 | 0.027962 |
| **Total** (limit: 800) | **449** | **0.214319** |

The cost is an estimate at paid-tier prices. The 51 calls of the T193 report are not in the total.

## Limits

- Three runs per set, on one day and one model. Runs at temperature 0 still differ.
- One solution decides the first criterion. We do not know how often students write such code.
- The effect of version 1 or 2 on `eval/dev` and `eval/own` is unknown: they were not run.
- We did not check that the model really writes the fields in the order of the schema; the call log
  does not keep the raw answer.
- The sets, predictions and call logs are in `out/t195`, which Git ignores.
