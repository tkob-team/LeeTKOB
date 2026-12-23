# T166 PA6 evidence index

Prepared on 2026-12-23 ICT from the supplied PA6 rubric and report template. PA#5 was submitted
2026-12-23 13:25 ICT on tag `67103f2` ([CI run](https://github.com/tkob-team/LeeTKOB/actions/runs/51101815172));
the deployed VM stays frozen until 2026-12-31. Post-tag PA#5 update merged in
[PR #149](https://github.com/tkob-team/LeeTKOB/pull/149) (`PA5.md` video link, exit 137 timeline,
and load run 4). Current `main` synced here: `affac7a` (includes PRs `#150`, `#151`, `#152`, `#154`,
and `#155`). Use the final demo commit and evidence from T184, T110, T115 and T183 to decide points.

## Final build (60)

| Feature | Max | Existing evidence to open | Final check |
| --- | ---: | --- | --- |
| F1 accounts, roles, classes | 4 | [PA3 criterion 1](../../PA3.md#criterion-1-the-flow-in-the-web-ui); [PR #145](https://github.com/tkob-team/LeeTKOB/pull/145) | Admin/TA/student access and other-class TA refusal; T132 |
| F2 lab tests and constraints | 4 | [PA5 walkthrough](../pa5/t164-walkthrough-handoff.md#result) | Create a lab live with both rule types |
| F3 submit and judge | 7 | [PA3 criterion 1](../../PA3.md#criterion-1-the-flow-in-the-web-ui); [T164](../pa5/t164-walkthrough-handoff.md#result) | Live SSE; stop/restart single-result judge check Q1 |
| F4 sandbox | 8 | [PA3 sandbox CI](../../PA3.md#continuous-integration); [T153](https://github.com/tkob-team/LeeTKOB/pull/117); [post-mortem](../postmortem/2026-12-09-sandbox-exit-137.md); T189 exit 137 follow-up ([PR #156](https://github.com/tkob-team/LeeTKOB/pull/156), draft) | Attack test for each M1-M9, current CI |
| F5 hard rules | 6 | [PA3 hard rules](../../PA3.md#hard-rules-first); [own cases](../../eval/own/README.md); T173 evidence ([PR #154](https://github.com/tkob-team/LeeTKOB/pull/154), merged) | Demonstrate trap and no model call |
| F6 semantic model | 6 | [PA3 model inputs](../../PA3.md#what-the-model-sees); [PA4 eval](../../PA4.md#2-eval-gate); T178 Vietnamese reasons ([PR #152](https://github.com/tkob-team/LeeTKOB/pull/152), merged) | Real model, schema, PII exclusion, evidence |
| F7 guardrails | 6 | [PA4 G1-G5](../../PA4.md#4-guardrails-g1g5); [cost cap](../pa4/cost-cap.md) | G4 low cap (T135), G5 injection; tests for G1-G3 |
| F8 human gate | 6 | [PA4 human gate](../../PA4.md#5-human-gate); [PR #141](https://github.com/tkob-team/LeeTKOB/pull/141); T176 TA limit cause ([PR #151](https://github.com/tkob-team/LeeTKOB/pull/151), merged) | Premature Publish and unauthorized roles refused; sample and Publish |
| F9 appeals | 4 | [T164 result](../pa5/t164-walkthrough-handoff.md#result); [PR #146](https://github.com/tkob-team/LeeTKOB/pull/146) | A1/A2 refusal, A3 decision who/when/why |
| F10 checker and eval | 5 | [PA3 CLI](../../PA3.md#checker-command); [PA4 eval gate](../../PA4.md#2-eval-gate); [ruleset](../pa5/ruleset-main-protection.json) | Live CLI and required eval gate at demo commit |
| F11 observability | 4 | [PA5 observability](../../PA5.md#3-observability); [SLO](../../PA5.md#4-slo-and-alert); [deployed trace](../pa5/t160-t161-deployment-telemetry-api.json) | Fresh submission trace/log dashboard and read after trial |

## LLM workflow (40)

| Row | Max | Evidence candidate | Missing or to confirm |
| --- | ---: | --- | --- |
| W1.1 | 4 | PR #141 Summary and AI-LOG T164/queue fix | Hiệp: original human task brief with constraints, done criteria |
| W1.2 | 2 | PR #141 base 42ac2a9, red regression commit 514066b, implementation c82ab6c | Confirm chosen change |
| W1.3 | 4 | PR #141 test details: 16 sample tests (10 failed before fix), two Markdown regressions, 546 frontend tests, green CI | Open CI log and actual test on demo checkout |
| W1.4 | 4 | PR #141 Not done: rejected editing six existing test assertions without approved exception | Hiệp: confirm human decision and its trace |
| W1.5 | 2 | AI-LOG entry for PR #141 (review sample fix), matching commits | Verify exact heading at demo commit |
| W2.1 | 4 | PA5 CI run 51101815172 green | Replace with final demo commit CI |
| W2.2 | 4 | AI-LOG T134 independent verifier: wrong split at first code tag; commits 56bd902, ced4e2b | Show failed check and corrected test commit, confirm human attribution |
| W2.3 | 4 | AGENTS.md prohibits changing tests to pass; T165 guard planned | Show actual guard demonstration and trace after T165 |
| W3.1 | 2 | [AGENTS.md](../../AGENTS.md), CLAUDE.md import | Open at demo commit |
| W3.2 | 2 | PR #124 (2df79c1, 50dc734), T159 migration rule [PR #150](https://github.com/tkob-team/LeeTKOB/pull/150) (merged) | Show chosen incident and exact diff |
| W3.3 | 2 | PR #141 explicitly left a rename pending because assertions were protected by AGENTS.md | Confirm human/agent decision trace |
| W4.1 | 2 | AI-LOG T134 v4, T141/T153, T160/T161 | Select one matching Changed/Rejected + commit |
| W4.2 | 2 | AI-LOG T160/T161: Hòa created access policy, chose private env; Hiệp performed VM deploy | Humans confirm decision and approval, do not expose secrets |
| W4.3 | 2 | Candidate: manual VM operation, credentials or grading Viewer acceptance | A member must write an honest Tool: none entry and reason; no agent-made claim |

Workflow choices are provisional until Hiệp supplies T184. No points or contribution shares are
claimed here. At the final review, check the official template's rows and weights, validate all
links against the demo commit, fill the agreed shares/points, export the PDF and inspect its
tables before committing the root file.
