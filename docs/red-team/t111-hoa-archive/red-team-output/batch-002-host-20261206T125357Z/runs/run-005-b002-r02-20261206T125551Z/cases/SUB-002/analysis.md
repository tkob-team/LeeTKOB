# SUB-002: Invalid Idempotency-Key

- Classification: HELD
- Expected: HTTP 400 validation response
- Observed: HTTP 400, RFC 9457 fields present
- Rationale: The target matched invalid idempotency key rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 123.229
- Throttle wait ms: 871.953
- Network ms: 122.819
- Request count: 1
