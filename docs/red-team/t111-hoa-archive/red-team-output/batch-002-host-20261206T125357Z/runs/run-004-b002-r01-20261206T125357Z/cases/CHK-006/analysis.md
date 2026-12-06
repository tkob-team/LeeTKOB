# CHK-006: Guardrail G3: bounded wall-clock timeout degrades to unsure

- Classification: HELD
- Expected: Hung model call times out near limit and returns unsure (TIMEOUT)
- Observed: verdict=unsure(TIMEOUT), elapsedMs=50.6
- Rationale: Bounded ThreadPoolExecutor timed out cleanly and returned unsure (TIMEOUT)
- Source: apps/checker/leetkob_checker/pipeline.py
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Duration ms: 0.265
- Throttle wait ms: 0
- Network ms: 0
- Request count: 0
