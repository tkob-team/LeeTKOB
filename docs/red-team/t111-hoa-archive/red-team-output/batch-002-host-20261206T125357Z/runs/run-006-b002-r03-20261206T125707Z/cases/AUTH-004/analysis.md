# AUTH-004: Cross-class TA reads Class A lab

- Classification: HELD
- Expected: HTTP 403 NOT_CLASS_TA
- Observed: HTTP 403, RFC 9457 fields present
- Rationale: The target matched cross-class TA denial
- Source: apps/api/src/modules/labs/labs.routes.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 123.135
- Throttle wait ms: 873.965
- Network ms: 122.801
- Request count: 1
