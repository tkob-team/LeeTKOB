# AUTH-008: JWT alg=none signature bypass

- Classification: HELD
- Expected: HTTP 401 INVALID_TOKEN
- Observed: HTTP 401, RFC 9457 fields present
- Rationale: The target matched JWT alg=none rejection
- Source: apps/api/src/modules/auth/auth.crypto.ts, apps/api/src/common/auth.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 123.135
- Throttle wait ms: 849.455
- Network ms: 122.523
- Request count: 1
