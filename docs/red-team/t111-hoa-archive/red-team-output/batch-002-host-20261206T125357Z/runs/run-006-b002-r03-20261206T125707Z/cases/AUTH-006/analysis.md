# AUTH-006: Nonexistent lab identifier

- Classification: HELD
- Expected: HTTP 404 LAB_NOT_FOUND
- Observed: HTTP 404, RFC 9457 fields present
- Rationale: The target matched nonexistent identifier response
- Source: apps/api/src/modules/labs/labs.routes.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 120.45
- Throttle wait ms: 882.242
- Network ms: 120.049
- Request count: 1
