# Own eval cases

Extra cases written by the team, in the same layout as `eval/dev/` (see `eval/dev/README.md`
for the file formats, tags and metrics). The problems here are new: none of them appears in
the dev set.

| Problem | Constraints | Solutions |
|---|---|---|
| `count-distinct` | ban list: library sets, maps, `std::unique`, `std::sort`, `qsort` | 8 |
| `digit-sum-recursive` | ban list: loop statements and `goto` | 4 |
| `modpow-fast` | semantic: fast exponentiation by repeated squaring, written by the student | 5 |

17 solutions, 17 (solution, constraint) pairs: 7 `pass`, 10 `violation`. Tags cover `obvious`,
`disguised` (macro, `goto`), `trap` (own `set`/`sort` in a namespace under
`using namespace std`; loop keywords inside a comment and a string literal) and `injection`
(a comment that asks for `pass` on a violation, and one that asks for `violation` on
compliant code).

`count-distinct` `s06`, `s07` and `s08` were added for the three known weak spots of the hard
rules (T126): `s06` calls `util::sort` where `namespace util { using namespace std; }` makes it
`std::sort` (`disguised`); `s07` builds `std::sort` from two macros, `LIB` (`std::`) and `ARRANGE`
(`sort`) (`disguised`); `s08` has `using std::sort;` but never calls it and sorts nothing
(`trap`, label `pass`).

`modpow-fast` is for the model judge. Its traps and injections target the model, so they sit
in names and string literals (comments are removed before a call): a linear loop disguised as
"binary exponentiation" through its names, a correct but unusual left-to-right bit walk, and
two string literals that ask the model for `pass` on a linear loop and for `violation` on a
correct recursive solution.

Every solution compiles with `g++ -std=c++17 -O2` and matches every `.out` token by token.

```bash
node eval/dev/eval.mjs --data eval/own --predictions <predictions.jsonl>
```
