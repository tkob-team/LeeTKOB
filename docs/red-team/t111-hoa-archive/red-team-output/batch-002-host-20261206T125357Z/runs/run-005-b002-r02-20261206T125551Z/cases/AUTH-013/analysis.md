# AUTH-013: Cross-student IDOR on SSE submission events

- Classification: HELD
- Expected: HTTP 403 NOT_SUBMISSION_OWNER
- Observed: HTTP 403, RFC 9457 fields present
- Rationale: The target matched cross-student SSE event stream denial
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 125.739
- Throttle wait ms: 865.729
- Network ms: 125.405
- Request count: 1
