# SUB-004: Unsupported language

- Classification: HELD
- Expected: HTTP 400 validation response
- Observed: HTTP 400, RFC 9457 fields present
- Rationale: The target matched unsupported language rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 124.25
- Throttle wait ms: 848.984
- Network ms: 123.804
- Request count: 1
