# WF-004: Pass sampling, TA review decision, Publish, and post-Publish student grade view

- Classification: HELD
- Expected: TA review + Publish succeeds after deadline, >=10% pass sampled, and student receives publishedDeductions & finalScore
- Observed: badLine=400, publish=200, published=true, hasPublishedGrades=true, passSample=1/1
- Rationale: TA reviewed all pending findings, 10% pass sample held, Publish succeeded, and student received published deductions
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts, apps/api/src/modules/review/review.routes.ts
- Impact: Human-gate review and grade publication flow enforced
- Remediation: Keep human-gate integration tests
- Limitations: None recorded
- Duration ms: 11182.762
- Throttle wait ms: 4096.334
- Network ms: 1025.474
- Request count: 6
