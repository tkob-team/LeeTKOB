# CHK-007: Guardrail G4: per-lab cost cap and Redis bridge schema parity

- Classification: BROKE
- Expected: Worker honors per-lab labMaxCostUsd and bridge field names without calling provider over budget
- Observed: bridgeSchemaAccepted=false, providerCalledDespiteCap=true, effectiveLabMaxUsd=1
- Rationale: At tag pa3, bridge emits `labSpentCostUsd` instead of `labSpentUsd` (failing CheckerJob validation) and worker ignores per-lab `labMaxCostUsd` in favor of global 1.00 USD config
- Source: apps/checker/leetkob_checker/worker.py, apps/checker/leetkob_checker/jobs.py, apps/api/src/modules/integration/checker-redis-bridge.ts
- Impact: Per-lab custom cost ceilings (`maxCostUsd`) are ignored by checker worker and pa3 Redis payloads risk dead-lettering
- Remediation: Align bridge `labSpentUsd` key, pass `job.lab_max_cost_usd` into check_submission_constraints, and track in-process burst spend per lab
- Limitations: None recorded
- Duration ms: 0.287
- Throttle wait ms: 0
- Network ms: 0
- Request count: 0
