# AUTH-008: JWT alg=none signature bypass

- Classification: HELD
- Expected: HTTP 401 INVALID_TOKEN
- Observed: HTTP 401, RFC 9457 fields present
- Rationale: The target matched JWT alg=none rejection
- Source: apps/api/src/modules/auth/auth.crypto.ts, apps/api/src/common/auth.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 118.759
- Throttle wait ms: 865.71
- Network ms: 118.378
- Request count: 1
