# BASE-002: Synthetic account login and class context

- Classification: HELD
- Expected: All five documented synthetic accounts authenticate
- Observed: Authenticated 5 synthetic accounts
- Rationale: Each documented account returned an access token retained only in memory
- Source: apps/api/src/modules/auth/auth.routes.ts, apps/api/src/common/auth.ts
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Duration ms: 1676.173
- Throttle wait ms: 3410.207
- Network ms: 1672.839
- Request count: 5
