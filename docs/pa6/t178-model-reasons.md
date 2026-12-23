# T178 Vietnamese model explanations

Local check, 2026-12-23 ICT (UTC+07). Base 67103f2.

- Both model prompts request Vietnamese reasons while leaving JSON keys, verdict values, evidence and C++ identifiers intact.
- Added a regression for the primary and verification prompt instructions.
- uv run --locked pytest tests/test_model_reason_language.py tests/test_prompt.py tests/test_model_judge.py -q: 25 pass.
- Ruff lint and format checks and source/new-test mypy pass.
- Whole checker mypy on Windows reports an existing os.geteuid attribute error in tests/test_cli.py (Linux-specific). Linux CI remains the complete quality gate.
- A live Gemini evaluation is required via the existing PR eval gate. Unit tests use fakes only; actual language compliance requires inspecting the resulting model reasons.

## Real evaluation follow-up

The [local own-set run](../../eval/runs/2026-12-23-t178-own/README.md) used Gemini 3.5 Flash
Lite without fallback. It passed all three official thresholds: zero wrongful deductions,
100% recall (10/10) and zero unsure (17 pairs). All five model reasons and three verification
reasons were Vietnamese, although some omitted diacritics. CI still checks dev and own.
