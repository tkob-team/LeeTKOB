# SUB-011: Post-deadline submission rejection

- Classification: HELD
- Expected: HTTP 409 DEADLINE_PASSED when submitting after lab dueAt
- Observed: HTTP 409, RFC 9457 fields present
- Rationale: The target matched post-deadline rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 382.819
- Throttle wait ms: 2627.345
- Network ms: 378.347
- Request count: 3
