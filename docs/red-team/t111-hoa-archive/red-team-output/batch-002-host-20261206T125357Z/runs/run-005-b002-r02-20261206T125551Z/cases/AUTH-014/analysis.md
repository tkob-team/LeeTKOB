# AUTH-014: Cross-class TA IDOR on SSE submission events

- Classification: BROKE
- Expected: HTTP 403 NOT_CLASS_TA
- Observed: HTTP 200, RFC 9457 fields missing
- Rationale: The target did not match cross-class TA SSE event stream denial
- Source: apps/api/src/modules/submissions/submissions.routes.ts
- Impact: Cross-class TA (Class B) can read realtime judge verdict stream of a Class A submission
- Remediation: Enforce isClassMember(lab.classId, principal.userId, 'TA') inside GET /api/v1/submissions/:submissionId/events
- Limitations: None recorded
- Duration ms: 126.185
- Throttle wait ms: 857.551
- Network ms: 125.853
- Request count: 1
