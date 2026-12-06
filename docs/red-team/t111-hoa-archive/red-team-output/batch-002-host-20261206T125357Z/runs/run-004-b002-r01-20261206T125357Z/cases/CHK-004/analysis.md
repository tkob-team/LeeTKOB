# CHK-004: Guardrail G1: schema validation and duplicate constraint IDs

- Classification: BROKE
- Expected: Invalid JSON and duplicate constraint IDs both degrade safely to unsure (INVALID_SCHEMA)
- Observed: invalidJson=unsure(INVALID_SCHEMA), duplicateId=pass
- Rationale: Invalid JSON degraded to INVALID_SCHEMA, but duplicate constraint IDs silently overwrote earlier `violation` with later `pass`
- Source: apps/checker/leetkob_checker/guardrails.py, apps/checker/leetkob_checker/pipeline.py
- Impact: If an LLM emits duplicate constraint IDs, a `violation` can be silently overwritten by a trailing `pass`
- Remediation: Count occurrences per constraint ID in guardrails.py and emit `unsure (INVALID_SCHEMA)` when count > 1
- Limitations: None recorded
- Duration ms: 0.297
- Throttle wait ms: 0
- Network ms: 0
- Request count: 0
