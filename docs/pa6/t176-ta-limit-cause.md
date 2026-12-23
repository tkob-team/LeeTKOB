# T176 TA queue limit causes

Local verification, 2026-12-23 ICT (UTC+07). Base 67103f2.

- Contract: GET /labs/{labId}/review-queue 1.4.0 already returns optional items[].limitCause.
- New regression test failed before the UI change at 13:03 because the CPU caption was absent.
- After the change, at 13:04, node node_modules/vitest/vitest.mjs run src/features/review-queue src/features/submit-judge: 20 files, 118 tests passed.
- The fixture exercises CPU, wall time, memory, output, a legacy TLE without a cause, and a pending submission. The UI retains judge codes and reuses the student caption formatter.
- npm run --silent lint, format:check and typecheck each exited 0 on Windows.
- No production deployment or live UI walkthrough was performed. Deployment verification follows T183.
