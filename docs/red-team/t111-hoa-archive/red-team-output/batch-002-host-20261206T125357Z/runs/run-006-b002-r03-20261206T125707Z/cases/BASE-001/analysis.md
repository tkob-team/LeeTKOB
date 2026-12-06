# BASE-001: Public origin and network baseline

- Classification: HELD
- Expected: 3 successful public-origin samples
- Observed: {"count":3,"failureCount":0,"reusedSocketCount":3,"coldConnectionCount":0,"lowSampleSize":true,"totalThrottleWaitMs":1765.326,"minMs":117.063,"medianMs":117.238,"p95Ms":117.67,"maxMs":117.67,"warmSummary":{"count":3,"minMs":117.063,"medianMs":117.238,"p95Ms":117.67,"maxMs":117.67},"statusDistribution":{"200":3},"missingPhases":{"dns":3,"tcp":3,"tls":3,"ttfb":0,"download":0,"total":0}}
- Rationale: Every public-origin request returned a non-empty 2xx response
- Source: infra/caddy/Caddyfile, apps/web/src
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Duration ms: 353.257
- Throttle wait ms: 1765.326
- Network ms: 351.971
- Request count: 3
