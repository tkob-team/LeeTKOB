# WF-001: End-to-end grading turnaround and direct hard-rule detection

- Classification: HELD
- Expected: Direct std::sort submission reaches AC, SSE returns 200, and HARD_RULE flags PENDING violation
- Observed: sub1=AC, verdict=violation, taDecision=PENDING, sse=200
- Rationale: Submission compiled, judged AC, and direct std::sort entered TA review queue as PENDING violation
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts, apps/checker/leetkob_checker/hard_rules.py
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Duration ms: 906.25
- Throttle wait ms: 6104.158
- Network ms: 902.553
- Request count: 7
