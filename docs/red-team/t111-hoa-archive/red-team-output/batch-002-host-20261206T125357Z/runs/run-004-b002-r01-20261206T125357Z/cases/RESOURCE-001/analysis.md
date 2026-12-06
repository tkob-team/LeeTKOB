# RESOURCE-001: Docker sandbox attack corpus

- Classification: HELD
- Expected: All documented attacks are blocked and the safe control passes
- Observed: Process exit code 0
- Rationale: The target attack runner completed successfully
- Source: apps/judge/src/attacks-runner.ts, apps/judge/attacks
- Impact: The documented resource isolation checks held
- Remediation: Keep the live attack suite in regression testing
- Limitations: None recorded
- Duration ms: 29923.942
- Throttle wait ms: 0
- Network ms: 0
- Request count: 0
