# SUB-007: 65,537-byte source rejection

- Classification: HELD
- Expected: HTTP 413 SOURCE_CODE_TOO_LARGE
- Observed: HTTP 413, RFC 9457 fields present
- Rationale: The target matched 65,537-byte rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 125.987
- Throttle wait ms: 731.911
- Network ms: 125.246
- Request count: 1
