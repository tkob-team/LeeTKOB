# BASE-002: Synthetic account login and class context

- Classification: HELD
- Expected: All five documented synthetic accounts authenticate
- Observed: Authenticated 5 synthetic accounts
- Rationale: Each documented account returned an access token retained only in memory
- Source: apps/api/src/modules/auth/auth.routes.ts, apps/api/src/common/auth.ts
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Duration ms: 907.02
- Throttle wait ms: 4143.767
- Network ms: 905.59
- Request count: 5
