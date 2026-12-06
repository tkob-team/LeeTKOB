# AUTH-011: Production dev-token (ROLE:UUID) bypass probe

- Classification: HELD
- Expected: HTTP 401 in production deployment
- Observed: HTTP 401, RFC 9457 fields present
- Rationale: The target matched dev-token disabled in production
- Source: apps/api/src/common/auth.ts
- Impact: Dev-only ROLE:UUID auth bypass is disabled
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 122.953
- Throttle wait ms: 865.072
- Network ms: 122.249
- Request count: 1
