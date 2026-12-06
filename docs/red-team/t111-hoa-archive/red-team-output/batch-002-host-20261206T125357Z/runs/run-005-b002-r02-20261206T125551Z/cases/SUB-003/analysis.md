# SUB-003: Malformed JSON body

- Classification: BROKE
- Expected: HTTP 400 parse response
- Observed: HTTP 500, RFC 9457 fields present
- Rationale: The target did not match malformed JSON rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: Unhandled server error (5xx) on invalid client input violates RFC 9457 4xx contract and pollutes 5xx SLO/logs
- Remediation: Enforce the documented contract before processing the request
- Limitations: None recorded
- Duration ms: 123.462
- Throttle wait ms: 859.311
- Network ms: 122.908
- Request count: 1
