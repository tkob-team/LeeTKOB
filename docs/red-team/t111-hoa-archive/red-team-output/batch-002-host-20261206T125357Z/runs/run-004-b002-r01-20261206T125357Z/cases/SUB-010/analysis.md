# SUB-010: Exactly one latest counted submission

- Classification: HELD
- Expected: The student list contains exactly one isCounted=true item
- Observed: HTTP 200, counted submissions 1
- Rationale: Only the latest submission is counted
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Duration ms: 131.237
- Throttle wait ms: 857.743
- Network ms: 130.696
- Request count: 1
