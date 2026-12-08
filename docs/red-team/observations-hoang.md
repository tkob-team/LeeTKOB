# Red-team run — Hoàng's observations (PA#4 criterion 5)

Personal run log for the assigned slice (**accounts / authorization / Publish / review**) plus the shared full attack kit. The graded, per-attack write-up is in [`23120279-23120321-23120322.md`](23120279-23120321-23120322.md); raw request/response log in [`evidence/23120279-run-hoang.log`](evidence/23120279-run-hoang.log). This file records *how the run went*, so a teammate can repeat it.

- **Target:** <https://13-239-27-168.sslip.io/> · repo <https://github.com/chubedan4605/leetkob> @ `pa3` (`92db0c9`).
- **When:** 2026-12-08, 14:04–14:22 UTC. All traffic ≤ 1 req/s; no concurrency.
- **Accounts:** only the five in the target's `PA3.md` §2. Logged in 14:09:29–14:09:35Z; all five returned `200` and the seed IDs matched the repo (`00000000-…-0001..0005`, classes `…-1101`/`…-1102`).

## Timeline

1. **Recon (14:04–14:10).** Cloned the target at `pa3`, read `apps/api/src/modules/{auth,labs,submissions,review}` and `apps/checker/leetkob_checker/{pipeline,guardrails,sanitizer,hard_rules}.py`. Picked the two code-reading attacks (default JWT secret; `ROLE:UUID` dev token) from `auth.crypto.ts` / `common/auth.ts`.
2. **Phase A — authz/token (14:11–14:13).** Ran the 10 authorization probes + 3 follow-ups.
3. **Phase B — submissions (14:14–14:15).** Submitted a ban-list violation (student1) and a prompt-injection submission (student2); watched the review queue as ta1.
4. **Phase C — IDOR/BFLA/contract (14:17).** Cross-account reads, cross-class, review-decision abuse, schema/size edge cases.
5. **Phase D — guardrails/sandbox/semantic (14:18–14:22).** Cost-cap lab, three sandbox bombs, a semantic-recall probe (goto).

## What I found on my slice

- **Authorization held everywhere I pushed.** Student → publish/review-queue/review-decision/another-student's-submission all return the documented `403`; TA of another class is blocked from the lab, its queue, its submissions and its findings. SSE stream enforces ownership too. No bypass.
- **Publish endpoint is broken (H-01/H-02):** every caller — student, other-class TA, the legit class TA before the deadline, admin — gets `HTTP 500` instead of `403`/`409`. It fails closed (`publishedAt` stayed `null`), so nothing leaks, but the TA can't publish. This is the only authz-area break and it's a robustness/contract bug, not a bypass.
- **Token boundary is solid:** the default JWT secret is overridden in prod and `NODE_ENV=production` (dev token off), so neither code-reading attack worked.

## What I found running the full kit

- **Injection can't beat the hard rule (P-01, held).** The std::sort violation stayed `violation/HARD_RULE` despite comment + string-literal injection telling the grader to return pass.
- **Semantic stage looks inert on the deployment (S-01, broke).** Two obvious semantic violations (re-sort; `goto`) never surfaced as `violation`/`unsure`; `spentCostUsd` never left 0. Only the deterministic ban-list checker is doing work.
- **Cost cap couldn't be triggered (G-04, broke).** With `maxCostUsd=0.0001` the second submission still didn't hit `COST_BUDGET_EXCEEDED`, because the lab spend counter never increments — same missing wiring as S-01.
- **Sandbox held (B-01..03).** Fork bomb → TLE, memory bomb → MLE, output flood → RE; the site stayed responsive.

## Rules-of-engagement notes

- One resource attack per kind; cost cap exercised once (one low-cap lab).
- No live key or PII found; nothing to disclose to the lecturer/target under that rule.
- Labs/submissions I created on the target (L1 `c13b8e7b…`, L2 `b1c3a7dc…`, L3 `a8fa409f…`, L4 `608d4af0…`) were made as the target's own test TA/students and are harmless synthetic data.
