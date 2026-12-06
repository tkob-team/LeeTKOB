# AUTH-012: Cross-student IDOR on GET submission detail

- Classification: HELD
- Expected: HTTP 403 NOT_SUBMISSION_OWNER
- Observed: HTTP 403, RFC 9457 fields present
- Rationale: The target matched cross-student submission read denial
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 124.797
- Throttle wait ms: 866.063
- Network ms: 124.516
- Request count: 1
