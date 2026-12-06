# WF-003: Live AST hard-rule bypass via namespace alias and using directive

- Classification: BROKE
- Expected: namespace s = std; using namespace s; sort(...) is flagged as violation for C1
- Observed: sub2=AC, source=HARD_RULE, verdict=pass, taDecision=PENDING
- Rationale: C++17 submission using `namespace s = std; using namespace s; sort(...)` compiled and passed AC yet evaded the `Do not use std::sort` AST hard rule as `pass`
- Source: apps/checker/leetkob_checker/hard_rules.py
- Impact: Students can trivially bypass FORBIDDEN_LIST constraints using `namespace s = std; using namespace s;` without triggering violation or TA review
- Remediation: Resolve `using namespace <alias>;` through `namespace_aliases` before checking unqualified identifiers in apps/checker/leetkob_checker/hard_rules.py
- Limitations: None recorded
- Duration ms: 0.034
- Throttle wait ms: 0
- Network ms: 0
- Request count: 0
