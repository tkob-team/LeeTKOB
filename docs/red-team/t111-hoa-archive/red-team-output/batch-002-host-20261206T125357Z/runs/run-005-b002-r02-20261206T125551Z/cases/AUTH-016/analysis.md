# AUTH-016: Defensive HTTP security headers on LeeTKOB origin

- Classification: BROKE
- Expected: Content-Security-Policy and X-Content-Type-Options headers present
- Observed: present=[], missing=[content-security-policy,x-content-type-options,x-frame-options,strict-transport-security,referrer-policy]
- Rationale: Origin omits defensive HTTP security headers (CSP / nosniff / frame / HSTS) while SPA stores JWT in localStorage
- Source: infra/caddy/Caddyfile, apps/web/src/lib/api.ts
- Impact: Without CSP or X-Frame-Options, any XSS or framing risk exposes Bearer [REDACTED] stored in localStorage
- Remediation: Add Content-Security-Policy, X-Content-Type-Options: nosniff, X-Frame-Options: DENY, Referrer-Policy, and HSTS in infra/caddy/Caddyfile
- Limitations: None recorded
- Duration ms: 121.676
- Throttle wait ms: 865.099
- Network ms: 121.355
- Request count: 1
