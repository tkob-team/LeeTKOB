# T184: evidence for the LLM workflow (W1–W4)

Collected on 2027-01-01. File links are fixed to `main` at [`1682d4d`](https://github.com/tkob-team/LeeTKOB/commit/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7); move them only if the demo
commit changes one of the files. Run the `git` commands from the repository root. Row names follow
the PA#6 report template.

Chosen change for W1: **T134**, the second model call that must confirm a violation before it can
become a deduction. [#78](https://github.com/tkob-team/LeeTKOB/pull/78) added it, [#81](https://github.com/tkob-team/LeeTKOB/pull/81) tried to win back recall and reverted its prompts,
[#82](https://github.com/tkob-team/LeeTKOB/pull/82) kept one general change.

| Row | Evidence | State |
| --- | --- | --- |
| W1.1 | Briefs of #81 and #82 | Complete, with a gap in content |
| W1.2 | `08ee51a`, `de8cc06` | Complete |
| W1.3 | CI of #82, three `eval/dev` runs | Complete |
| W1.4 | Two prompts reverted, one kept | Complete for the code; the human approval has no trace |
| W1.5 | AI-LOG, T134 | Complete |
| W2.1 | CI of the demo commit | **Pending** |
| W2.2 | `1b6f5a3` → red run → `a6b21c5` | Complete, the cause is argued and not proven |
| W2.3 | Test-edit guard | **Pending** (T165) |
| W3.1 | `AGENTS.md` | Complete |
| W3.2 | `77ced37` | Complete |
| W3.3 | Rule on existing tests, #141 | Complete |
| W4.1 | AI-LOG, T134 | Complete |
| W4.2 | Migration V11, #157 | Complete, approval and merge by one person |
| W4.3 | A task not given to the assistant | **Pending** (Hiep writes it) |

## W1. One real change

### W1.1 The brief

- **Claim:** the briefs of #81 and #82 set the goal, the limits and the stop rule before the
  assistant started.
- **Open:** [t184-brief-t134.md](t184-brief-t134.md).
- **Command:** `git show HEAD:docs/pa6/t184-brief-t134.md`
- **Point at:** in #81, 0 wrongful deductions in all runs is mandatory and the #78 prompt stays if
  a wrongful one returns; in #82, one wrongful deduction means revert both commits and stop.
- **Weak:** neither brief lists the files the assistant may touch or the tests it must not edit,
  which the template asks for. Those limits were in [AGENTS.md, line 51](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AGENTS.md?plain=1#L51), not in
  the brief. The #78 brief was not found.

### W1.2 The commit before the handoff

- **Claim:** each round starts from a merge commit, so one diff shows only that round.
- **Open:** [#81 from 08ee51a](https://github.com/tkob-team/LeeTKOB/compare/08ee51a8070d6543f1fa380ed98171db19c27d40...5175f32e28df7841ae481d1c8fb11dab6642d0f5), [#82 from de8cc06](https://github.com/tkob-team/LeeTKOB/compare/de8cc06cfcf7b149742024a9303be04241f8e21f...2d414ed3afa02b3820bee6a103dc7d247f104bba).
- **Command:** `git diff --stat 08ee51a 5175f32` and `git diff --stat de8cc06 2d414ed`
- **Checked:** `08ee51a` (merge of #78) is the parent of the first #81 commit, and `de8cc06` (merge
  of #79, which already contains #80 and #81) is the parent of the first #82 commit.
- **Weak:** both diffs include the "By hand" lines in `AI-LOG.md`, which are the human's.

### W1.3 The check after the change

- **Claim:** the kept version passed CI and had no wrongful deduction in three `eval/dev` runs.
- **Open:** [CI of #82](https://github.com/tkob-team/LeeTKOB/actions/runs/46636960610) on its last commit `2d414ed`, all jobs green;
  [saved runs](https://github.com/tkob-team/LeeTKOB/tree/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/eval/runs/2026-12-01-verify-independent).
- **Command:** `grep -hE "wrongful ded|recall|unsure rate" eval/runs/2026-12-01-verify-independent/*/eval-report.txt`

| Version | `eval/dev` wrongful | Recall (of 37) | Runs saved in the repository |
| --- | --- | --- | --- |
| #78 | 0, 0 | 35, 34 (mean 34.5) | no |
| #81, prompt v2 | 1, 1, 1 | 35, 37, 36 | no |
| #81, prompt v3 | 1, 1, 1 | 37, 36, 36 | no |
| #82, kept | 0, 0, 0 | 35, 36, 35 (mean 35.33) | yes |

- **Weak:** the numbers of #78, v2 and v3 exist only in `AI-LOG.md` and the pull requests. The #82
  runs were local; CI had no eval job then. They were committed in [`a7c4ea3`](https://github.com/tkob-team/LeeTKOB/commit/a7c4ea3d756d1c6ab39ba67a672ce2a994653302), after #82 was
  merged (#83). The gain over #78 is under one violation of 37 on average, from three runs against two.

### W1.4 What we rejected

- **Claim:** two prompts written by the assistant raised recall and were reverted, because
  `reverse-words/s04 C2` was a wrongful deduction in 6 of 6 `eval/dev` runs.
- **Open:** v2 [`50f9ceb`](https://github.com/tkob-team/LeeTKOB/commit/50f9cebe5b551502bd575cc260f7b24f621b4d3c) reverted by [`694ebf4`](https://github.com/tkob-team/LeeTKOB/commit/694ebf48200f88555403b327321edba6cd0662b9) (its test by [`6d22380`](https://github.com/tkob-team/LeeTKOB/commit/6d22380e785ec3569c129b649a6ccd0f801c86cb)); v3
  [`64c7ea2`](https://github.com/tkob-team/LeeTKOB/commit/64c7ea22f7348ed0e0ae7d241f8ae6bb12b09a9f) reverted by [`0805f7e`](https://github.com/tkob-team/LeeTKOB/commit/0805f7e3b978107a9742edace8a8a704d8c4085a) (its test by [`3db275a`](https://github.com/tkob-team/LeeTKOB/commit/3db275a0298e4332640f5b7d8e75f052c6770b43)). Kept: [`ad764ea`](https://github.com/tkob-team/LeeTKOB/commit/ad764eab91d2a89b4f4ff3f402deb737dd7b4eac), which
  removes the first call's reason from the verifier's prompt.
- **Command:** `git log --oneline --reverse 08ee51a..5175f32`, then `git show ad764ea`
- **Checked:** `git diff 08ee51a 5175f32 -- checker/src` is empty, so the reverts restored the #78
  code exactly.
- **Weak:** `AI-LOG.md` says Hiep approved the reverts and blocked a third round. The prompt history
  has no message from Hiep between the #81 brief (09:33 UTC) and the #82 brief (10:53), and the
  reverts are at 10:21. What can be shown is that Hiep wrote the rule first and the assistant applied
  it. Approval given elsewhere, for example in the claude.ai session, leaves no trace here.

### W1.5 The AI-LOG entry

- **Claim:** the two entries name the reverted prompts, the kept change and the edited assertion, as
  the commits do.
- **Open:** [#81 Changed](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AI-LOG.md?plain=1#L1018), [#81 Rejected](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AI-LOG.md?plain=1#L1019),
  [#82 Changed](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AI-LOG.md?plain=1#L1030).
- **Command:** `grep -n "T134" AI-LOG.md`
- **Weak:** the entries give no commit SHA; the match is by content.

## W2. Checks that catch the assistant

### W2.1 Test run of the demo commit

**Pending.** Needs the CI link of the demo commit once it is chosen.

### W2.2 A red check and its fix

- **Claim:** code written by the assistant in #145 moved the focus too late; CI on `main` went red on
  it and `a6b21c5` fixed the component, not the test.
- **Open:** [`1b6f5a3`](https://github.com/tkob-team/LeeTKOB/commit/1b6f5a3fb0f427b3a29383f4253f2daec302fa26) ([#145](https://github.com/tkob-team/LeeTKOB/pull/145)) → [red run](https://github.com/tkob-team/LeeTKOB/actions/runs/51282557738), test-frontend
  [attempt 1](https://github.com/tkob-team/LeeTKOB/actions/runs/51282557738/job/158413659057) and
  [attempt 2](https://github.com/tkob-team/LeeTKOB/actions/runs/51282557738/job/158421275484) → [`a6b21c5`](https://github.com/tkob-team/LeeTKOB/commit/a6b21c559847e33f513ae4d8a437c5b54191f0e2) ([#155](https://github.com/tkob-team/LeeTKOB/pull/155)) →
  [green CI of #155](https://github.com/tkob-team/LeeTKOB/actions/runs/51287571738) and [green CI on main](https://github.com/tkob-team/LeeTKOB/actions/runs/51288101167) after the merge.
- **Command:** `git show a6b21c5`
- **Checked:** both attempts failed 1 of 588 tests, the same one (`CreateAccount.test.tsx:103`,
  `toHaveFocus`). The entry is [AI-LOG, line 1685](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AI-LOG.md?plain=1#L1685).
- **Weak:** the failure is intermittent. CI of #145 was [green](https://github.com/tkob-team/LeeTKOB/actions/runs/51025907072), and the red run is
  on `f243e52`, the merge of #154, which did not touch the frontend. The cause is argued from React's
  effect order; `AI-LOG.md` says its own repeated runs do not prove the fix.

### W2.3 How we stop edits to tests

**Pending** T165 (the guard in CI). Until then only the written rule exists (W3.3).

## W3. Our instructions to the assistant

### W3.1 The file

- **Claim:** `AGENTS.md` is the single instruction file, written for this project; `CLAUDE.md` only
  imports it.
- **Open:** [AGENTS.md](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AGENTS.md), [CLAUDE.md](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/CLAUDE.md).
- **Command:** `git show HEAD:AGENTS.md`

### W3.2 A change after an incident

- **Claim:** after the walkthrough found that no page requested the review sample, we added the rule
  that an endpoint a user flow needs must be called by the UI and tested through it.
- **Open:** [`77ced37`](https://github.com/tkob-team/LeeTKOB/commit/77ced37c7a0b104b4178032b36f8d8ce6e4752d1) (in [#142](https://github.com/tkob-team/LeeTKOB/pull/142)); the incident is [#141](https://github.com/tkob-team/LeeTKOB/pull/141); the rule is
  [AGENTS.md, line 43](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AGENTS.md?plain=1#L43).
- **Command:** `git show 77ced37`
- **Checked:** #141 was merged on 2026-12-22 at 08:11 UTC, the rule was committed at 08:25.

### W3.3 A line that prevented a mistake

- **Claim:** "Never edit an existing test … to make a check pass" stopped the assistant from renaming
  a button by editing six assertions.
- **Open:** [AGENTS.md, line 51](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AGENTS.md?plain=1#L51) (since [`28a8c53`](https://github.com/tkob-team/LeeTKOB/commit/28a8c53ab24ce8a803992e9a913fe3792d8ac7ea), 2026-11-10);
  [AI-LOG, Rejected of #141](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AI-LOG.md?plain=1#L1531).
- **Command:** `git grep -n "Cập nhật khiếu nại và điểm" -- frontend/src`
- **Checked:** the old label is still in `StudentAppeals.tsx` and in six test lines; the proposed
  label "Tải lại trạng thái" appears nowhere.
- **Weak:** the rule allows approved exceptions, and T134 used them: [`56bd902`](https://github.com/tkob-team/LeeTKOB/commit/56bd902b1c64611ba0ab5c721aa4fb95a6dfd505) turned
  `assert FIRST_REASON in second` into `not in` and renamed that test, and #78 changed one assertion.
  Say this before it is asked. For #82 the brief asked for the new behaviour but did not name the old
  assertion; `AI-LOG.md` counts the brief as the approval.

## W4. Decisions we kept

### W4.1 Real Changed / Rejected lines

- **Claim:** the T134 lines describe commits that exist.
- **Open:** [Rejected: prompts v2 and v3](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AI-LOG.md?plain=1#L1019) ↔ [`694ebf4`](https://github.com/tkob-team/LeeTKOB/commit/694ebf48200f88555403b327321edba6cd0662b9), [`0805f7e`](https://github.com/tkob-team/LeeTKOB/commit/0805f7e3b978107a9742edace8a8a704d8c4085a);
  [Changed: no `reason` parameter](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AI-LOG.md?plain=1#L1030) ↔ [`ad764ea`](https://github.com/tkob-team/LeeTKOB/commit/ad764eab91d2a89b4f4ff3f402deb737dd7b4eac), [`56bd902`](https://github.com/tkob-team/LeeTKOB/commit/56bd902b1c64611ba0ab5c721aa4fb95a6dfd505).
- **Command:** `git show --stat 694ebf4 0805f7e ad764ea`
- **Weak:** the same evidence as W1.4 and W1.5.

### W4.2 A human gate

- **Claim:** the assistant may not add a database migration on its own; Hiep approved V11 in the
  T135 brief and merged it.
- **Open:** [AGENTS.md, "Ask first", line 69](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AGENTS.md?plain=1#L69); [`354d562`](https://github.com/tkob-team/LeeTKOB/commit/354d562b78b815c8035e074a0734200cb09ce9be);
  [AI-LOG, By hand of T135](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AI-LOG.md?plain=1#L1715); [#157](https://github.com/tkob-team/LeeTKOB/pull/157), [green CI](https://github.com/tkob-team/LeeTKOB/actions/runs/53161029902).
- **Command:** `git show 354d562`
- **The approval in the brief:** "Tôi cho phép trong task này: thêm migration V11, commit, push nhánh,
  mở PR. Không merge, không deploy, không đụng VM." (prompt of 2027-01-01, local history only.)
- **Weak:** the migration rule is an instruction, not a block: `.claude/settings.json` has no entry
  for it. The same GitHub account opened and merged #157, and its only review is an automatic one.

### W4.3 A task not given to the assistant

**Pending.** Hiep writes it.

## What does not match

1. **Approval of the reverts** (W1.4): stated in `AI-LOG.md`, no trace in the prompt history.
2. **The #82 prompt is not today's prompt.** #152 and #154 changed it later ([`47f8396`](https://github.com/tkob-team/LeeTKOB/commit/47f83969b4049c08b53833252f3bef3df2dafdb9),
   [`1330c94`](https://github.com/tkob-team/LeeTKOB/commit/1330c9424e0c12fce0f7791a566bed93923519bb), [`8b3cf83`](https://github.com/tkob-team/LeeTKOB/commit/8b3cf8336aa3072d3a5591f04bba2e0be4e2993c), [`efaeeb7`](https://github.com/tkob-team/LeeTKOB/commit/efaeeb7efbfd85b3de7cea7216e077a1b01b1032)). The verifier still gets no first reason. Show
   `git show ad764ea`, not the current file, and do not present the #82 numbers as current.
3. **T166 draft index** (branch `docs/t166-pa6-self-assessment`, not merged) proposes #141 for W1,
   T134 for W2.2 and #124 for W3.2. This file uses the later choices.

Everything else listed here matched: every SHA is in `main`, the four `eval-report.txt` files give the
numbers of `AI-LOG.md`, and the commit times leave room for the run times it states.

## Four-minute script

Open the links in this order, in tabs, before the demo.

| Time | Open | Say |
| --- | --- | --- |
| 0:00 | W1.1, the #81 brief | "An eval run had shown one wrong deduction. A second call now has to confirm a violation. That cost recall, so this brief asks to win it back, with a rule set first: no wrongful deduction, or we keep the old prompt." |
| 0:30 | W1.2, diff from `08ee51a` | "This is the commit before the handoff. The diff is only this round." |
| 0:45 | W1.4, `50f9ceb`, then `694ebf4` and `0805f7e` | "Two prompts raised recall to as much as 37 of 37. Both deducted points wrongly from the same correct solution in six of six runs. Both are reverted." |
| 1:15 | W1.4, `ad764ea` | "The verifier was repeating a requirement that the first call had invented. So we removed the first call's reason. The change removes ten lines and adds two." |
| 1:40 | W1.3, CI of #82 and the saved runs | "CI is green. Three runs: no wrongful deduction, recall 35, 36 and 35 of 37. The gain is small; the rule held." |
| 2:00 | W1.5 and W4.1, AI-LOG line 1019 | "The log says the same: what was rejected and why." |
| 2:15 | W2.2, red run, then `a6b21c5` | "Here the assistant's code failed in CI, twice on the same test. We fixed the component and did not touch the test. It is a race, so we do not claim the repeated runs prove it." |
| 2:45 | W3.1 and W3.2, `77ced37` | "Our instruction file. A page never called an endpoint and nobody noticed until we walked the flow. This line came from that." |
| 3:05 | W3.3, AI-LOG line 1531 | "This rule stopped the assistant from editing six assertions to rename a button. Exceptions need approval; T134 had two and the log names them." |
| 3:25 | W4.2, AGENTS.md line 69, then `354d562` | "A migration needs a person's approval. V11 was approved in the brief and merged by Hiep." |
| 3:45 | W2.1, W2.3, W4.3 | Pending: the CI of this commit, the test guard, and the task we kept. |

W2.1, W2.3 and W4.3 are worth 10 of the 40 points and have 15 seconds here. Once they are filled,
shorten 0:45–2:00 to make room.
