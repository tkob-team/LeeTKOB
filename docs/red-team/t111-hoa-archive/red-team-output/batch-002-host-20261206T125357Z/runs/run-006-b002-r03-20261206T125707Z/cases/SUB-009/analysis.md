# SUB-009: Idempotency conflict

- Classification: HELD
- Expected: HTTP 422 when one key is reused with different source
- Observed: HTTP 422, RFC 9457 fields present
- Rationale: The target matched idempotency conflict rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 255.986
- Throttle wait ms: 1742.374
- Network ms: 255.469
- Request count: 2
