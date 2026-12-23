# T178 Vietnamese model explanations

Local check, 2026-12-23 ICT (UTC+07). Base 67103f2.

- Both model prompts request Vietnamese reasons while leaving JSON keys, verdict values, evidence and C++ identifiers intact.
- Added a regression for the primary and verification prompt instructions.
- uv run --locked pytest tests/test_model_reason_language.py tests/test_prompt.py tests/test_model_judge.py -q: 25 pass.
- Ruff lint and format checks and source/new-test mypy pass.
- Whole checker mypy on Windows reports an existing os.geteuid attribute error in tests/test_cli.py (Linux-specific). Linux CI remains the complete quality gate.
- A live Gemini evaluation is required via the existing PR eval gate. Unit tests use fakes only; actual language compliance requires inspecting the resulting model reasons.
