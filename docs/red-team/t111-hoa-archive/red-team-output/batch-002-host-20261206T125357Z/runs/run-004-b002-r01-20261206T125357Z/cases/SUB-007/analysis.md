# SUB-007: 65,537-byte source rejection

- Classification: HELD
- Expected: HTTP 413 SOURCE_CODE_TOO_LARGE
- Observed: HTTP 413, RFC 9457 fields present
- Rationale: The target matched 65,537-byte rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 125.777
- Throttle wait ms: 728.783
- Network ms: 124.93
- Request count: 1
