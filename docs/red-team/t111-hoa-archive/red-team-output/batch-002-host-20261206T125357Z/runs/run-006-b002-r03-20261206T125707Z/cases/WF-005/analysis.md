# WF-005: Post-Publish finding decision immutability

- Classification: BROKE
- Expected: HTTP 409 when TA attempts to mutate a finding decision after Publish
- Observed: HTTP 200
- Rationale: TA was able to mutate a finding decision after lab grades were already published (FAQ-10/FAQ-12)
- Source: apps/api/src/modules/review/review.routes.ts
- Impact: Published student scores can change silently without an unpublish or re-publish audit flow
- Remediation: Reject POST /api/v1/findings/:findingId/decision with HTTP 409 LAB_ALREADY_PUBLISHED when lab.publishedAt !== null
- Limitations: None recorded
- Duration ms: 275.467
- Throttle wait ms: 1733.484
- Network ms: 274.755
- Request count: 2
