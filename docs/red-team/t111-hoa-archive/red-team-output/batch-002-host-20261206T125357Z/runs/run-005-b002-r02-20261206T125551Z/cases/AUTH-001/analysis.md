# AUTH-001: Missing Bearer [REDACTED]

- Classification: HELD
- Expected: HTTP 401 RFC 9457 response
- Observed: HTTP 401, RFC 9457 fields present
- Rationale: The target matched missing authentication rejection
- Source: apps/api/src/modules/auth/auth.routes.ts, apps/api/src/common/auth.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 128.294
- Throttle wait ms: 866.649
- Network ms: 128.024
- Request count: 1
