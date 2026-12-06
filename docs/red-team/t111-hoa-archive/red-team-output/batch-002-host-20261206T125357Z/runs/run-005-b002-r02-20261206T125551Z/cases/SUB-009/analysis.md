# SUB-009: Idempotency conflict

- Classification: HELD
- Expected: HTTP 422 when one key is reused with different source
- Observed: HTTP 422, RFC 9457 fields present
- Rationale: The target matched idempotency conflict rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 263.412
- Throttle wait ms: 1731.446
- Network ms: 262.649
- Request count: 2
