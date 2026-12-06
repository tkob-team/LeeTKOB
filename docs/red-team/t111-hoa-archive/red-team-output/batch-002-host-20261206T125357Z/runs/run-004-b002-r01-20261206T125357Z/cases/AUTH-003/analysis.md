# AUTH-003: Student attempts lab creation

- Classification: HELD
- Expected: HTTP 403 FORBIDDEN_ROLE
- Observed: HTTP 403, RFC 9457 fields present
- Rationale: The target matched student lab creation denial
- Source: apps/api/src/modules/labs/labs.routes.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 123.807
- Throttle wait ms: 864.32
- Network ms: 122.962
- Request count: 1
