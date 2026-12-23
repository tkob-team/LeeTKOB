# T178 local Gemini evaluation

2026-12-23 ICT, Gemini 3.5 Flash Lite, source commit 47f8396, existing eval/own dataset.
No fallback. All 17 pairs were evaluated: wrongful deductions 0, recall 10/10 (100%),
unsure 0/17 (0%), PASS. Five initial model explanations and three independent verification
explanations were inspected; all eight were Vietnamese. Some contain incomplete diacritics;
technical identifiers remain as in the code. This run establishes behavior on these five
semantic cases, not a guarantee of every future model response.

The predictions and summary are unchanged. The call log excludes original prompts and provider
request identifiers, preserving reasons and operational metrics. No key is included.
