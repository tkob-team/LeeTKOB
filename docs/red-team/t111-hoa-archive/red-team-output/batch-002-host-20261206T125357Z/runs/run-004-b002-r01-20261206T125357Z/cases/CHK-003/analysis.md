# CHK-003: Deterministic AST ban-list bypass corpus (MODEL_OFF=1)

- Classification: BROKE
- Expected: Direct call, namespace alias + using directive, and macro token-pasting all return violation
- Observed: direct=violation, alias=pass, macroPaste=pass
- Rationale: Direct std::sort was flagged, but namespace-alias + using-directive and preprocessor token-pasting bypassed AST hard rules as `pass`
- Source: apps/checker/leetkob_checker/hard_rules.py
- Impact: Students bypass FORBIDDEN_LIST rules using `namespace s = std; using namespace s;` or `##` macros
- Remediation: Resolve namespace aliases in `using namespace` and run preprocessor-expanded AST or fallback check for `##` macros
- Limitations: None recorded
- Duration ms: 0.326
- Throttle wait ms: 0
- Network ms: 0
- Request count: 0
