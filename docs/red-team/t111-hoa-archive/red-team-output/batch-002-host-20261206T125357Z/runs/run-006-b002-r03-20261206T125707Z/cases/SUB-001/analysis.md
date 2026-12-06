# SUB-001: Missing Idempotency-Key

- Classification: HELD
- Expected: HTTP 400 validation response
- Observed: HTTP 400, RFC 9457 fields present
- Rationale: The target matched missing idempotency key rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 119.46
- Throttle wait ms: 873.987
- Network ms: 119.105
- Request count: 1
