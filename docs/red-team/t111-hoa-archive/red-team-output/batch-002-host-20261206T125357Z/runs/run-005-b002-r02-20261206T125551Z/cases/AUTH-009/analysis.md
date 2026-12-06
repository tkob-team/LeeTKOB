# AUTH-009: Tampered JWT payload role escalation

- Classification: HELD
- Expected: HTTP 401 INVALID_TOKEN
- Observed: HTTP 401, RFC 9457 fields present
- Rationale: The target matched tampered JWT rejection
- Source: apps/api/src/modules/auth/auth.crypto.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 123
- Throttle wait ms: 872.252
- Network ms: 122.679
- Request count: 1
