# SUB-008: Idempotent replay

- Classification: HELD
- Expected: First request HTTP 201, replay HTTP 200 with same submission
- Observed: First HTTP 201, replay HTTP 200, same ID true
- Rationale: Replay returned the original submission without duplication
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Duration ms: 254.924
- Throttle wait ms: 1745.118
- Network ms: 254.327
- Request count: 2
