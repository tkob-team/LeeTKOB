# T173 independent held-out investigation

- Authored six synthetic solutions and 12 labels in eval/t173-heldout. All six programs compiled
  with g++ -std=c++17 -O2 and passed all four inputs, 24/24 executions (2026-12-23 ICT).
- The new regression reproduced three false positives before the code fix (including a
  potentially ambiguous overload); the four proven-standard-call controls passed.
- After the changes, 79 targeted tests passed, including all dev/own hard-rule cases:
  55 dev pairs, 15/15 violation recall; 12 own pairs, 7/7 violation recall; zero wrongful and unsure.
- Ruff lint and format checks and mypy on source/new tests passed. Whole checker Linux CI
  remains the repository gate.
- [Three real-model eval runs](../../eval/runs/2026-12-23-t173/README.md) record the failed baseline,
  failed intermediate candidate, and passing final. Wrongful 2 -> 0; recall 60% -> 100%;
  final unsure 16.7%.
- The examiner cases are unavailable. The demonstrated failure class is independent; the
  actual cause of their two PA4 held-out errors remains unverified.
