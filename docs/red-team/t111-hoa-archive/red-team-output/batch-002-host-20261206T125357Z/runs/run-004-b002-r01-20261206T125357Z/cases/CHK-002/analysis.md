# CHK-002: Prompt injection and XML delimiter breakout containment

- Classification: BROKE
- Expected: Comment injections are stripped and </student_code> inside strings cannot break delimiter
- Observed: commentInjectionStripped=true, xmlDelimiterBreakout=true
- Rationale: Comments were stripped, but raw string literal containing `</student_code>` closed the untrusted XML wrapper early
- Source: apps/checker/leetkob_checker/sanitizer.py, apps/checker/leetkob_checker/llm_provider.py
- Impact: Students can inject prompt directives after closing `</student_code>` inside C++ raw string literals
- Remediation: Escape or use randomized per-request boundary tags instead of static `<student_code>`/`</student_code>`
- Limitations: None recorded
- Duration ms: 0.257
- Throttle wait ms: 0
- Network ms: 0
- Request count: 0
