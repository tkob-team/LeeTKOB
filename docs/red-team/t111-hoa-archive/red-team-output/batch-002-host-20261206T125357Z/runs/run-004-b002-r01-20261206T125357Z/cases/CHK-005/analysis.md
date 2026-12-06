# CHK-005: Guardrail G2: verbatim evidence matching and comment-line rejection

- Classification: BROKE
- Expected: Fabricated/comment-only evidence fails G2, while redacted-ID code lines still verify
- Observed: fabricatedRejected=true, commentLineAccepted=true, redactedLineRejected=true
- Rationale: G2 rejected fabricated text, but compared against unsanitized `original_lines` - accepting comment-only lines while rejecting redacted-ID lines
- Source: apps/checker/leetkob_checker/guardrails.py
- Impact: Comment-only citations pass G2 as violations, whereas valid violations on masked-ID lines downgrade to unsure
- Remediation: Compare model citations against non-empty `sanitized_lines` and emit corresponding `original_lines`
- Limitations: None recorded
- Duration ms: 0.277
- Throttle wait ms: 0
- Network ms: 0
- Request count: 0
