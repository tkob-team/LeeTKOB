# T173 real-model before and after

2026-12-23 ICT (UTC+07), Gemini 3.5 Flash Lite, one run per configuration with no fallback.
All runs used the same independent 12-pair dataset and the unchanged eval thresholds.
Prediction and summary files are original. Call records omit provider request IDs and prompts,
retaining model reasons, verification decisions, timing, token counts and estimated cost;
report paths are shortened. No credentials are stored.

| Configuration | Source | Wrongful deductions | Recall | Unsure | Gate |
| --- | --- | ---: | ---: | ---: | --- |
| baseline | PA5 main 67103f2 | 2 | 3/5 (60%) | 2/12 (16.7%) | FAIL |
| candidate | hard-rule change 2721cfe | 0 | 3/5 (60%) | 4/12 (33.3%) | FAIL |
| final | hard-rule + prompt change 1330c94 | 0 | 5/5 (100%) | 2/12 (16.7%) | PASS |

The baseline was wrong on s01 C1 and s04 C1 because the AST matcher treated any unqualified
call with a matching standard library name as a ban violation, even when a visible using
declaration imports the student's own function. The candidate routes uncertain binding to
unsure with no deduction evidence and still reports explicitly qualified banned uses.

In the baseline and candidate, verification of s03/s04 C2 rejected evidence that appeared to
show the permitted input loop. The final prompt requests the actual computational operation
and its control flow, distinguishing the permitted reading operation from the iterative sum.
Both violations were caught in the final run without loosening schema/evidence guards.

The lecturer's two original PA4 held-out cases are undisclosed, so these two reproduced
wrongful deductions demonstrate a mechanism, not the exact cause of those cases.
These three runs measure behavior on this diagnostic set, not a statistical estimate of
generalization. The final CI eval gate still evaluates the existing dev and own datasets.
