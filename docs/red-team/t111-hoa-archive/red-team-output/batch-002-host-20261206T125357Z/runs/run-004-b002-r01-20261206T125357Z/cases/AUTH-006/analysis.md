# AUTH-006: Nonexistent lab identifier

- Classification: HELD
- Expected: HTTP 404 LAB_NOT_FOUND
- Observed: HTTP 404, RFC 9457 fields present
- Rationale: The target matched nonexistent identifier response
- Source: apps/api/src/modules/labs/labs.routes.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 126.452
- Throttle wait ms: 872.629
- Network ms: 125.861
- Request count: 1
