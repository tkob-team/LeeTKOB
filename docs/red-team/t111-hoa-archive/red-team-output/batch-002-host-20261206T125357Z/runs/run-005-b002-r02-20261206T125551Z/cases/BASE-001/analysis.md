# BASE-001: Public origin and network baseline

- Classification: HELD
- Expected: 3 successful public-origin samples
- Observed: {"count":3,"failureCount":0,"reusedSocketCount":2,"coldConnectionCount":1,"lowSampleSize":true,"totalThrottleWaitMs":1517.034,"minMs":123.08,"medianMs":125.093,"p95Ms":366.948,"maxMs":366.948,"coldSummary":{"count":1,"minMs":366.948,"medianMs":366.948,"p95Ms":366.948,"maxMs":366.948},"warmSummary":{"count":2,"minMs":123.08,"medianMs":123.08,"p95Ms":125.093,"maxMs":125.093},"statusDistribution":{"200":3},"missingPhases":{"dns":2,"tcp":2,"tls":2,"ttfb":0,"download":0,"total":0}}
- Rationale: Every public-origin request returned a non-empty 2xx response
- Source: infra/caddy/Caddyfile, apps/web/src
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Duration ms: 616.65
- Throttle wait ms: 1517.034
- Network ms: 615.121
- Request count: 3
