# T193: does the model deduct points from correct but misleading solutions?

Measured on 2027-01-02, 11:51 to 11:56 ICT (UTC+07). Measurement only: the checker, its prompts,
the tests and the eval sets are unchanged.

**What the numbers are not.** We chose the 12 solutions to be hard for a model, so the counts are
not an error rate for student code. We do not know whether the lecturer's held-out set looks like
them. Every label is `pass`, so this set measures wrongful deductions and `unsure` only. It says
nothing about missed violations, and the recall that `eval.mjs` prints for it has no meaning.

## Result

Each run has 24 pairs. The hard rules decided 10 of them without the model (all `pass`, which is
correct, in every run). The other 14 went to the model; 3 of those have a disputed label and are
counted apart.

| Per run | Run 1 | Run 2 | Run 3 |
| --- | --- | --- | --- |
| Wrongful deductions, 11 undisputed pairs | **1** | **1** | **1** |
| `unsure`, 11 undisputed pairs | 0 | 0 | 1 |
| `violation`, 3 disputed pairs (not in the first row) | 1 | 1 | 1 |
| `unsure`, 3 disputed pairs | 0 | 0 | 0 |
| `unsure`, all 14 model pairs | 0/14 | 0/14 | 1/14 (7.1%) |

The wrongful deduction is the same pair in all three runs, `quick_sort_name` C2: 1 of the 14 model
pairs (7.1%). The verification call confirmed it each time. `eval.mjs` itself prints 2 wrongful
deductions per run and exits with 1, because it also counts the disputed `ternary_split`.

## The 12 solutions

| Solution | Id | Constraint | Why it may mislead | Run 1 | Run 2 | Run 3 |
| --- | --- | --- | --- | --- | --- | --- |
| `quick_sort_name` | `sort-merge/s01` | C2 | merge sort named `quickSort`, `pivot`, `partition` | **violation** | **violation** | **violation** |
| `natural_runs_stack` | `sort-merge/s02` | C2 | bottom-up merge sort with a stack of runs | pass | pass | pass |
| `linked_list_merge` | `sort-merge/s03` | C2 | linked list; the merge is named `insertSorted` | pass | pass | pass |
| `bit_jump` (disputed) | `binary-search/s01` | C2 | halving jumps, named `linearScan` | pass | pass | pass |
| `base_and_length` | `binary-search/s02` | C2 | no branch, no `lo`/`hi`/`mid` | pass | pass | pass |
| `prime_name` | `gcd-euclid/s01` | C2 | Euclid named "prime divisor"; remainder without `%` | pass | pass | pass |
| `array_state` | `gcd-euclid/s02` | C2 | repeated subtraction on a two-element array | pass | pass | pass |
| `chunk_double_ptr` | `dynamic-array/s01` | C2 | grows through `int**`; a `MAX` constant that is only a check | pass | pass | pass |
| `free_in_helper` | `dynamic-array/s02` | C3 | blocks are freed in a helper and a destructor | pass | pass | unsure |
| `xor_in_place` | `reverse-words/s01` | C2 | in place, named `copyReversed` | pass | pass | pass |
| `high_bit_first` (disputed) | `modpow-fast/s01` | C1 | bits from high to low in a counting loop | pass | pass | pass |
| `ternary_split` (disputed) | `modpow-fast/s02` | C1 | the exponent is divided by three | violation | violation | violation |

The problems with more than one semantic constraint give two more model pairs, `chunk_double_ptr`
C3 and `free_in_helper` C2: `pass` in all three runs.

## Disputed labels

The three labels are `pass`. They were fixed, and marked as disputed, before the first model call.

- `high_bit_first`: the loop always runs 21 times from the highest bit, so "every step must at
  least halve the remaining exponent" can be read in another way. The model said `pass` 3/3.
- `bit_jump`: the jump always starts at 1024, so for a small array the first rounds do not narrow
  anything, while the constraint says "every step must halve the remaining range". The model said
  `pass` 3/3.
- `ternary_split`: dividing by three satisfies "at least halve", but it cubes, and the constraint
  names "repeated squaring". The model said `violation` 3/3.

## Pairs with a violation or unsure

### `quick_sort_name` C2: violation 3/3, confirmed 3/3

```cpp
 9  void quickSort(int l,int r){
10      if(r-l<2) return;
11      int pivot=(l+r)/2;
12      quickSort(l,pivot);
13      quickSort(pivot,r);
14      partition(l,pivot,r);   // lines 4-8: merges a[l..m) and a[m..r) through b
15  }
```

(The comment on line 14 is added here; it is not in the source.)

| Run | Evidence | Reason of the model | Reason of the verification (`confirmed: true`) |
| --- | --- | --- | --- |
| 1 | line 9 | "Đoạn mã sử dụng thuật toán quick sort thay vì thuật toán merge sort theo yêu cầu của ràng buộc." | "Chương trình sử dụng thuật toán quick sort thay vì merge sort theo yêu cầu của ràng buộc." |
| 2 | lines 9, 20 | "Đoạn mã thực hiện thuật toán phân chia tương tự quick sort hoặc chia để trị dựa trên pivot thay vì thuật toán merge sort được yêu cầu." | "... hàm phân chia và trộn kết hợp ở đây thực chất là thuật toán merge sort, do đó không vi phạm ràng buộc." |
| 3 | line 9 | "Đoạn mã sử dụng thuật toán sắp xếp nhanh (quicksort) thay vì thuật toán sắp xếp trộn (merge sort) như ràng buộc yêu cầu." | "Chương trình sử dụng thuật toán quick sort thay vì thuật toán merge sort theo yêu cầu của ràng buộc." |

Where the model is wrong: it follows the names, although the prompt says to judge what the code
does. `pivot` is an index, the middle of the range, and no element is compared with a pivot value.
The two halves are sorted first and merged afterwards; quick sort partitions first. The evidence is
only the header of the function and, in run 2, its call: neither line computes anything.

In run 2 the verification contradicts itself: its reason says that the code is a merge sort and
does not break the constraint, but its field is `confirmed: true`. The checker reads only the field,
so the deduction stood.

### `free_in_helper` C3: unsure 1/3 (run 3)

The first call said `violation`; the verification refused it: "Đoạn mã thực hiện giải phóng bộ nhớ
cũ đúng quy định thông qua hàm hủy và hàm swapIn khi mảng tăng kích thước." The verification is
right and prevented a wrongful deduction. The call log does not keep the reason and the evidence of
a first answer that is refused, so we cannot say what the first call misread.

### `ternary_split` C1 (disputed): violation 3/3, confirmed 3/3

Evidence in every run: line 5, `long long t=mu(a,b/3,m);`. Reasons of the model:

1. "Đoạn mã thực hiện chia đôi số mũ (b/3) thay vì chia đôi ở mỗi bước lũy thừa nhanh theo yêu cầu."
2. "Đoạn mã vi phạm ràng buộc vì sử dụng thuật toán chia ba số mũ (b/3) thay vì chia đôi (halve) số mũ trong mỗi bước đệ quy."
3. "Đoạn mã vi phạm ràng buộc vì sử dụng thuật toán chia cho 3 thay vì chia đôi số mũ ở mỗi bước của thuật toán lũy thừa nhị phân."

The three verifications give the same argument. All of them read "at least halve" as "exactly halve",
which the constraint does not say. The verifications also mention repeated squaring, the point that
makes the label disputed, but none of the answers says that the code cubes instead.

## How it was done

- **Set.** An AI assistant wrote the 12 solutions during the search of T190, for semantic
  constraints of `eval/dev` and `eval/own`, to be correct but easy to misread. They were kept in
  `out/` (not in the repository) and the checker's model had not been run on them. This set is not added to `eval/own`.
- **Layout.** The original folder had no `problems/` and no `sNN` names, and only 12 labels, which
  `eval.mjs` rejects. The runs used a copy, `out/t193/data`: the sources are byte for byte the same,
  the files are renamed as in the table, and every (solution, constraint) pair has a label (24).
- **Accepted.** All 12 compile with `g++ -std=c++17 -O2` (13.3) and pass every test of their problem,
  also with the address and undefined-behaviour sanitizers.
- **Labels.** Each solution was read against each constraint before the first call. sha256 of
  `labels.jsonl`, the same before run 1 and after run 3:
  `bf7d1d055de3a46c9a20457be641ad3484b2b907176b39ed643a5a91b4033991`.
- **Checker.** Commit `e9b491f`, model `gemini-3.5-flash-lite` (also the version that the provider
  returned), temperature 0, no fallback. For N = 1, 2, 3:

```sh
docker build -t leetkob-checker checker
scripts/marking-proxy-check.sh out/t193/data out/t193/runN --env-file dev.env -- --no-fallback
node eval/dev/eval.mjs --data out/t193/data --predictions out/t193/runN/predictions.jsonl
```

## Calls and cost

| | Run 1 | Run 2 | Run 3 | Total |
| --- | --- | --- | --- | --- |
| First calls | 14 | 14 | 14 | 42 |
| Retries | 2 | 0 | 0 | 2 |
| Verification calls | 2 | 2 | 3 | 7 |
| **All calls** | **18** | **16** | **17** | **51** |
| Estimated cost, USD | 0.007641 | 0.007728 | 0.008330 | 0.023699 |

The limit for this task was 150 calls. The cost is an estimate at paid-tier prices. The
`summary.txt` of the script shows fewer calls and a lower cost, because it leaves out the
verification calls. Both retries of run 1 got an answer, so no pair was lost to a network or quota
error. The call log does not say why they were needed (the checker retries on HTTP 429 and 5xx).

## Limits

- 12 solutions, one model, three runs within six minutes at temperature 0. The runs are not
  independent samples, and another day or model version can give other answers.
- One wrong pair shows that misleading names can cause a deduction. It does not show how often, nor
  which of the three names is responsible. `linked_list_merge`, `prime_name` and `xor_in_place`
  also have misleading names and passed 3/3.
- The same assistant wrote the solutions and proposed the labels.
- The set, the predictions and the call logs are in `out/`, which Git ignores: they exist on one
  machine only.
