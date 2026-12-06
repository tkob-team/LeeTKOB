# AUTH-005: Malformed lab identifier

- Classification: HELD
- Expected: HTTP 400 validation response
- Observed: HTTP 400, RFC 9457 fields present
- Rationale: The target matched malformed identifier rejection
- Source: apps/api/src/modules/labs/labs.routes.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 118.485
- Throttle wait ms: 865.005
- Network ms: 118.199
- Request count: 1
