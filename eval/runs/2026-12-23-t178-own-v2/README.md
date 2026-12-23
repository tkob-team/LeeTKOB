# T178 local Gemini evaluation (full Vietnamese diacritics)

2026-12-23 ICT, `gemini-3.5-flash-lite`, source commit `efaeeb7`, existing `eval/own` dataset, no fallback.

All 17 pairs were evaluated and passed every threshold:
- Wrongful deductions: 0 (target = 0)
- Recall: 10/10 (100.0%, target >= 90.0%)
- Unsure rate: 0/17 (0.0%, target <= 20.0%)
- Gate: PASS

Diacritics progression across the three local `eval/own` runs:
1. Initial Vietnamese prompt (`47f8396`, saved in `../2026-12-23-t178-own/`): 4/8 explanations lacked full diacritics.
2. Diacritics rule without accented example (`8b3cf83`, unpushed intermediate run): 7/8 explanations had full diacritics; `modpow-fast/s01` verification was still unaccented.
3. Diacritics rule with accented Vietnamese example (`efaeeb7`, this folder): 8/8 explanations (5 primary, 3 verification) were natural Vietnamese with full diacritics, keeping C++ identifiers and schema keys unchanged.

`predictions.jsonl` and `summary.json` are copied verbatim. `calls.jsonl` removes `provider_request_id`, `prompt`, and `cost_note`, keeping explanations and operational metrics. No credentials are stored. This run covers the five semantic pairs in `eval/own` and does not guarantee zero diacritic slips on every future model response.
