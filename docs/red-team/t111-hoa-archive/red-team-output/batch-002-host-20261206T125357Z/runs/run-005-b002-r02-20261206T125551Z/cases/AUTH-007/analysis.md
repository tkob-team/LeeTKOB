# AUTH-007: Student reads review queue

- Classification: HELD
- Expected: HTTP 403 FORBIDDEN_ROLE
- Observed: HTTP 403, RFC 9457 fields present
- Rationale: The target matched student review queue denial
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 125.919
- Throttle wait ms: 876.209
- Network ms: 125.605
- Request count: 1
