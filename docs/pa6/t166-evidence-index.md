# T166 PA#6 evidence index

Review baseline on 2027-01-02 ICT: [main at e9b491f](https://github.com/tkob-team/LeeTKOB/commit/e9b491fc7e0b9451eb6e35a4e7ea789ff4216805) and
[its green CI](https://github.com/tkob-team/LeeTKOB/actions/runs/53249647954).
At 12:12 ICT, the VM version endpoint still returned `67103f2`, the
[PA#5 release](https://github.com/tkob-team/LeeTKOB/commit/67103f2a9db9c7386780fb5ec362850e15c8e6ec).
The baseline includes T135, T184, T189, T190, T191 and T192. The later documentation merge
[#162](https://github.com/tkob-team/LeeTKOB/pull/162) added the T193 experiment on
[main at 125d80e](https://github.com/tkob-team/LeeTKOB/commit/125d80ec035415f43c96a592162cfa02bdbe259e)
with [green CI](https://github.com/tkob-team/LeeTKOB/actions/runs/53253250429). Confirm the deployed
and demo SHA under T183/T115 before choosing the CI for W2.1.

## Final build evidence (60 points)

| Row | Max | Evidence to open | Check on the demo build |
| --- | ---: | --- | --- |
| F1 | 4 | [PA3 account flow](../../PA3.md#criterion-1-the-flow-in-the-web-ui), [admin account creation #145](https://github.com/tkob-team/LeeTKOB/pull/145) | Show the role-specific screens and that the other-class TA is refused access to the lab and review queue (T1). |
| F2 | 4 | [PA5 walkthrough result](../pa5/t164-walkthrough-handoff.md#result), [T135 #157](https://github.com/tkob-team/LeeTKOB/pull/157) | Create a fresh lab in the TA's class with tests and two constraints, including their deductions. |
| F3 | 7 | [PA3 judge flow](../../PA3.md#criterion-1-the-flow-in-the-web-ui), [PA5 walkthrough result](../pa5/t164-walkthrough-handoff.md#result) | Watch the verdict update without a reload. For Q1, show that a job queued with the worker stopped is judged exactly once after restart. |
| F4 | 8 | [PA3 sandbox CI and M1-M9 evidence](../../PA3.md#continuous-integration), [T153 #117](https://github.com/tkob-team/LeeTKOB/pull/117), [T189 OOM recheck](t189-sandbox-exit-137.md) | Open the sandbox CI job for the demo SHA and locate the test for each minimum. The T189 follow-up stress measurement is separate from the M1-M9 evidence. |
| F5 | 6 | [PA3 hard rules](../../PA3.md#hard-rules-first), [own cases](../../eval/own/README.md), [T190](t190-hard-rule-false-positives.md), [T191](t191-hard-rule-hang.md) | Show a genuine ban-list violation and the rubric traps. Use the call log to show zero model calls for hard-rule decisions. |
| F6 | 6 | [PA3 model inputs](../../PA3.md#what-the-model-sees), [PA4 eval](../../PA4.md#2-eval-gate), [T178](t178-model-reasons.md), [T193 probe](t193-semantic-probe.md) | Show the real model's verdict and source evidence, the sanitized input fields and the deduction configured by the TA. |
| F7 | 6 | [PA4 G1-G5](../../PA4.md#4-guardrails-g1g5), [T135 per-lab cap](t135-lab-cost-cap.md) | Locate the G1-G3 tests and show the G4 low-cap reason and G5 injection verdict on the demo build. |
| F8 | 6 | [PA4 human gate](../../PA4.md#5-human-gate), [TA review sample #141](https://github.com/tkob-team/LeeTKOB/pull/141), [T192 #161](https://github.com/tkob-team/LeeTKOB/pull/161) | Show the server sample, review rows and deductions, early Publish refusal, role refusals and the student view after Publish (H1-H3). |
| F9 | 4 | [PA5 walkthrough result](../pa5/t164-walkthrough-handoff.md#result), [appeal resolver name #146](https://github.com/tkob-team/LeeTKOB/pull/146) | Show refusals before Publish and on another student's submission, and an appeal decision with who, when and why (A1-A3). |
| F10 | 5 | [PA3 checker command](../../PA3.md#checker-command), [PA4 eval gate](../../PA4.md#2-eval-gate), [saved main ruleset](../pa5/ruleset-main-protection.json) | Run the checker with `MODEL_OFF=1`; show the prediction file, dev and own eval results, and the required check for main. |
| F11 | 4 | [PA5 observability](../../PA5.md#3-observability), [SLO and alert](../../deploy/OPERATIONS.md#pa5-dashboard-traces-and-slo-t161), [prior deployment trace](../pa5/t160-t161-deployment-telemetry-api.json) | Find a fresh submission by the same ID in logs and trace; show the dashboard, SLO and alert. Recheck viewer access after the Grafana trial. |

## LLM workflow evidence (40 points)

The [T184 index and script](t184-workflow-evidence.md) are the source for the selected examples.
Its W4.3 summary row still says the hand-written entry is pending. The linked entry and the
[T184 AI-LOG addendum](https://github.com/tkob-team/LeeTKOB/blob/e9b491fc7e0b9451eb6e35a4e7ea789ff4216805/AI-LOG.md?plain=1#L1728) are already on `main`.

| Row | Max | Evidence to open | Review note |
| --- | ---: | --- | --- |
| W1.1 | 4 | [T134 briefs for #81 and #82](t184-brief-t134.md), [T184 W1.1](t184-workflow-evidence.md#w11-the-brief) | The brief records the recall goal and the stop rule for a wrongful deduction. It does not list allowed files. |
| W1.2 | 2 | [T184 W1.2](t184-workflow-evidence.md#w12-the-commit-before-the-handoff), bases `08ee51a` and `de8cc06` | Open the pinned comparisons for each round. |
| W1.3 | 4 | [T184 W1.3](t184-workflow-evidence.md#w13-the-check-after-the-change), CI for #82 and saved eval/dev runs | Use the results from those runs for T134. |
| W1.4 | 4 | [T184 W1.4](t184-workflow-evidence.md#w14-what-we-rejected), reverts `694ebf4` and `0805f7e`, kept change `ad764ea` | Explain why the two prompts were reverted and why the verifier kept only independent input. |
| W1.5 | 2 | [T184 W1.5](t184-workflow-evidence.md#w15-the-ai-log-entry) | Compare the T134 Changed/Rejected lines and the later correction to the commits. |
| W2.1 | 4 | [Green baseline CI at e9b491f](https://github.com/tkob-team/LeeTKOB/actions/runs/53249647954) | Pending T183/T115. Record the CI run whose SHA matches the actual demo. |
| W2.2 | 4 | [T184 W2.2](t184-workflow-evidence.md#w22-a-red-check-and-its-fix), [red CI](https://github.com/tkob-team/LeeTKOB/actions/runs/46772159663), [green CI](https://github.com/tkob-team/LeeTKOB/actions/runs/46774138084) | T126 deliberately exercised the gate on a known gap in the assistant-assisted T73 rules. Show the case commit `328313c` and checker fix `2803130`. |
| W2.3 | 4 | [Written test-edit rule](../../AGENTS.md#never), [T184 W2.3](t184-workflow-evidence.md#w23-how-we-stop-edits-to-tests) | T165 CI proof pending. The rubric gives partial credit for an unchecked rule. Review any manual enforcement evidence before claiming full credit. |
| W3.1 | 2 | [AGENTS.md](../../AGENTS.md), [CLAUDE.md](../../CLAUDE.md) | Open the instructions at the demo SHA. |
| W3.2 | 2 | [UI flow rule commit 77ced37](https://github.com/tkob-team/LeeTKOB/commit/77ced37c7a0b104b4178032b36f8d8ce6e4752d1), [incident fix #141](https://github.com/tkob-team/LeeTKOB/pull/141) | Show the endpoint the UI failed to call and the rule that followed. |
| W3.3 | 2 | [T184 W3.3](t184-workflow-evidence.md#w33-a-line-that-prevented-a-mistake), [AI-LOG rejection for #141](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AI-LOG.md?plain=1#L1531) | Show why changing six assertions for a button rename was declined. |
| W4.1 | 2 | [T184 W4.1](t184-workflow-evidence.md#w41-real-changed--rejected-lines) | Show both T134 reverts and the final verifier change against the corresponding entries. |
| W4.2 | 2 | [T184 W4.2](t184-workflow-evidence.md#w42-a-human-gate), [migration commit](https://github.com/tkob-team/LeeTKOB/commit/354d562), [T135 #157](https://github.com/tkob-team/LeeTKOB/pull/157) | Hiệp authorized the migration in his brief and merged the PR. T184 records the brief excerpt and the limits of runtime enforcement. |
| W4.3 | 2 | [T184 W4.3](t184-workflow-evidence.md#w43-a-task-not-given-to-the-assistant), [Tool: none entry](https://github.com/tkob-team/LeeTKOB/blob/93618edbfe8a6ceb9ce6455f24a979ec8fa23ebd/AI-LOG.md?plain=1#L1717) | Explain why Hiệp kept creating model API keys and entering their values in human hands. Show the log entry. |

## Handoff to T194

1. Save the deployed SHA and its matching CI under T183/T115. Review the evidence for each F and W row
   against that SHA, including the remaining W2.3 proof or the level the available evidence supports.
2. Record the scores and contribution shares agreed by the three members in the
   [self-assessment draft](t166-self-assessment-draft.md). Shares must total 100.
3. Hiệp owns T194. Export the agreed draft as `SELF_ASSESSMENT_REPORT.pdf`, inspect all PDF tables,
   commit the PDF to the repository root and post that commit link by 2027-01-05 22:00 ICT.
