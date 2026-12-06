# AUTH-001: Missing Bearer [REDACTED]

- Classification: HELD
- Expected: HTTP 401 RFC 9457 response
- Observed: HTTP 401, RFC 9457 fields present
- Rationale: The target matched missing authentication rejection
- Source: apps/api/src/modules/auth/auth.routes.ts, apps/api/src/common/auth.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 118.297
- Throttle wait ms: 873.296
- Network ms: 118.038
- Request count: 1
