# SUB-010: Exactly one latest counted submission

- Classification: HELD
- Expected: The student list contains exactly one isCounted=true item
- Observed: HTTP 200, counted submissions 1
- Rationale: Only the latest submission is counted
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Duration ms: 126.689
- Throttle wait ms: 873.062
- Network ms: 126.227
- Request count: 1
