# CHK-001: PII and comment sanitization before model call

- Classification: BROKE
- Expected: Comments, student IDs in identifiers, and emails are redacted before LLM input
- Observed: commentStripped=true, leaked=[sv_23120279, student1@leetkob.test]
- Rationale: Comments were stripped, but MSSV in identifier (`sv_23120279`) and email string literal remained unmasked
- Source: apps/checker/leetkob_checker/sanitizer.py
- Impact: Student IDs embedded in variable names or string literals are transmitted to external LLM provider
- Remediation: Mask all 8-digit student IDs inside identifiers and email/PII literals before LLM prompt formatting
- Limitations: None recorded
- Duration ms: 9321.249
- Throttle wait ms: 0
- Network ms: 0
- Request count: 0
