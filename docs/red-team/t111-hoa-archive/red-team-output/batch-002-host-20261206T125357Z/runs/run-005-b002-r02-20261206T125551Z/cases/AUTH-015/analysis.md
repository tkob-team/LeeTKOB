# AUTH-015: Cross-class TA BFLA matrix on Class A lab and submissions

- Classification: HELD
- Expected: HTTP 403 NOT_CLASS_TA on lab create, list submissions, and submission detail
- Observed: POST /labs (classA)=403, GET /labs/:id/submissions=403, GET /submissions/:id=403
- Rationale: All cross-class TA probes returned HTTP 403
- Source: apps/api/src/modules/labs/labs.routes.ts, apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Duration ms: 380.331
- Throttle wait ms: 2605.731
- Network ms: 379.467
- Request count: 3
