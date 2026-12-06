# BASE-001: Public origin and network baseline

- Classification: HELD
- Expected: 3 successful public-origin samples
- Observed: {"count":3,"failureCount":0,"reusedSocketCount":2,"coldConnectionCount":1,"lowSampleSize":true,"totalThrottleWaitMs":1497.47,"minMs":122.032,"medianMs":124.017,"p95Ms":380.485,"maxMs":380.485,"coldSummary":{"count":1,"minMs":380.485,"medianMs":380.485,"p95Ms":380.485,"maxMs":380.485},"warmSummary":{"count":2,"minMs":122.032,"medianMs":122.032,"p95Ms":124.017,"maxMs":124.017},"statusDistribution":{"200":3},"missingPhases":{"dns":2,"tcp":2,"tls":2,"ttfb":0,"download":0,"total":0}}
- Rationale: Every public-origin request returned a non-empty 2xx response
- Source: infra/caddy/Caddyfile, apps/web/src
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Duration ms: 629.683
- Throttle wait ms: 1497.47
- Network ms: 626.534
- Request count: 3
