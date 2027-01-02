# T152 normalized verdict reuse

Baseline: `125d80e`. V12 adds `findings.normalized_code_sha256` and an index for model findings.
The original code hash and the constraint text hash remain available for the exact-code lookup.

| Case | Expected behavior |
| --- | --- |
| Same lab and same constraint, comment or horizontal-spacing change | One model call across both submissions. Each submission retains its original code hash, and the copied finding displays the newer source line. |
| Changed code token, changed constraint text or different lab | A new grading decision. The earlier cached finding is outside the match. |
| Literal or preprocessor content differs, evidence lines move, or parser sees ambiguous input | The normalized key does not match or is unavailable. An exact raw-hash match remains eligible. |
| Old finding with a V7 raw hash and no V12 hash | Exact-match reuse remains available without rewriting existing findings. |
| Unusable cached line number | Use the normal semantic judge and let its evidence checks validate the new decision. |

The cache keeps line breaks and token separators. It collapses existing horizontal whitespace
runs and removes indentation or trailing spaces outside protected source ranges. It preserves
literals, directive lines and original identifiers. The checker evaluates hard rules before it
consults this model cache, and the TA's deduction stays outside the model verdict.

## Verification

On 2027-01-02 ICT, the checker verification used Linux, Python 3.12.16, Node 22.24.0,
PostgreSQL 17 Testcontainers and the locked project dependencies. From `checker/`:

```sh
uv run --locked ruff check --no-fix .
uv run --locked ruff format --check .
uv run --locked mypy --strict
uv run --locked pytest -q
```

Ruff lint, format and mypy passed. Pytest reported 505 passed in 82.33 seconds.
The previous checker from `125d80e` was tested with just the V12 migration added to its
migration directory. Its original hash storage, exact reuse and comment-only cache-miss
tests all passed (3 passed). For the new backend checkout, Java 25 ran:

```sh
./mvnw -B -ntp -Dtest=Pa3BoundariesMigrationTest,ReviewQueueDeductionG5Test test
```

The Maven Windows wrapper ran the equivalent command against PostgreSQL 17.12. Flyway
applied V12 and the two test classes passed all 8 tests. These checks used local databases
and fake model responses.

The approved change to the old comment test flips its expectation from two model calls to one.
The existing exact-match, original-hash, constraint-text and cross-lab tests still apply.

## Rollout

Apply V12 before starting the new checker. Use the DB backup and queue-drain steps in the release
runbook. V12 adds a nullable column and an index, with no backfill. A rollback to the previous
checker keeps V12 on the database and falls back to its existing exact-hash behavior.
