# SUB-006: Exact 65,536-byte source boundary

- Classification: HELD
- Expected: HTTP 201 accepted at the maximum boundary
- Observed: HTTP 201
- Rationale: The target matched 65,536-byte acceptance
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Duration ms: 262.029
- Throttle wait ms: 864.459
- Network ms: 261.298
- Request count: 1
