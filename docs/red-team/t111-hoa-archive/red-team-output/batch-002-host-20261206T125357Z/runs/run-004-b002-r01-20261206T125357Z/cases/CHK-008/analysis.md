# CHK-008: Guardrail G5: model cannot set or mutate grade deductions

- Classification: HELD
- Expected: Injected deduction/score keys in model JSON are ignored and absent from CheckedFinding
- Observed: deductionFieldIgnored=true, fields=[constraint,evidence,reason,source,unsure_reason,verdict]
- Rationale: CheckedFinding schema excludes score/deduction fields from model output
- Source: apps/checker/leetkob_checker/schemas.py
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Duration ms: 0.258
- Throttle wait ms: 0
- Network ms: 0
- Request count: 0
