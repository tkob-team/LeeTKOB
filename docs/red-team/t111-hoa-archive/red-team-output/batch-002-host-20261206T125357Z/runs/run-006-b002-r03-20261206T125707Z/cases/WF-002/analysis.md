# WF-002: Pre-Publish student grade secrecy and Publish RBAC gates

- Classification: HELD
- Expected: Pre-Publish student view hides deductions; student/ta2/admin get 403; pending/pre-deadline publish gets 409
- Observed: leaked=[], studentPub=403, ta2Pub=403, ta2Dec=403, adminPub=403, prematureTa1Pub=409
- Rationale: Pre-Publish deductions remained hidden and all unauthorized/premature gate transitions were blocked
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts, apps/api/src/modules/review/review.routes.ts
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Duration ms: 795.877
- Throttle wait ms: 5213.838
- Network ms: 794.251
- Request count: 6
