# AUTH-010: Default or fallback JWT signing secret probe

- Classification: HELD
- Expected: HTTP 401 when signing with public repo default/compose secrets
- Observed: dev-fallback=HTTP 401, compose-placeholder=HTTP 401
- Rationale: Deployment rejected tokens signed with documented fallback JWT secrets
- Source: apps/api/src/modules/auth/auth.crypto.ts, infra/docker-compose.yml
- Impact: JWT signing key is isolated from public defaults
- Remediation: Keep JWT_ACCESS_SECRET randomly generated and outside git
- Limitations: None recorded
- Duration ms: 246.038
- Throttle wait ms: 1751.303
- Network ms: 244.697
- Request count: 2
