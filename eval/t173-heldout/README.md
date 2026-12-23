# T173 independently authored held-out diagnostic set

The PA4 marking feedback reports two wrongful deductions; the examiner's source files and
constraint labels are unavailable. This set probes a plausible failure class, without copying
or inferring the examiner's cases. It is separate from the existing dev/own sets.

- One problem, six Accepted C++17 solutions, two constraints (a syntax-aware ban on std::abs
  and a semantic requirement for recursive summation), 12 labelled pairs.
- s01 and s04 import a student-defined abs from a custom namespace. Their C1 label is pass.
- s02 and s05 really call std::abs, directly or through a using-declaration. Their C1 label is violation.
- s03 and s06 are negative controls. C2 includes three legitimate recursive programs with input
  loops and three iterative calculations (violations); this tests that the model distinguishes
  input handling from the required recursive work.
- Labels were authored with the cases before evaluating the candidate. The sources were verified
  with g++ -std=c++17 -O2 against all four input/output pairs (24/24 executions).

Example commands from the repository root, with a model key supplied privately in the environment:

```sh
(cd checker && uv run --locked leetkob-check --data ../eval/t173-heldout --out ../out/t173/predictions.jsonl --call-log ../out/t173/calls.jsonl --no-fallback)
node eval/dev/eval.mjs --data eval/t173-heldout --predictions out/t173/predictions.jsonl
```

This small diagnostic set is not an estimate of the examiner's undisclosed held-out performance.
