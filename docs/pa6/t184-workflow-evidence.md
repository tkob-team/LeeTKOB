# T184: evidence for the LLM workflow (W1–W4)

Collected on 2027-01-01. File links are fixed to `main` at [`1682d4d`](https://github.com/tkob-team/LeeTKOB/commit/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7); move them only if the demo
commit changes one of the files. Run the `git` commands from the repository root. Row names follow
the PA#6 report template.

Chosen change for W1: **T134**, the second model call that must confirm a violation before it can
become a deduction. [#78](https://github.com/tkob-team/LeeTKOB/pull/78) added it, [#81](https://github.com/tkob-team/LeeTKOB/pull/81) tried to win back recall and reverted its prompts,
[#82](https://github.com/tkob-team/LeeTKOB/pull/82) kept one general change.

| Row | Evidence | State |
| --- | --- | --- |
| W1.1 | Briefs of #81 and #82, with `AGENTS.md` | Complete, the briefs list no files |
| W1.2 | `08ee51a`, `de8cc06` | Complete |
| W1.3 | CI of #82, three `eval/dev` runs | Complete |
| W1.4 | Two prompts reverted, one change kept | Complete |
| W1.5 | AI-LOG, T134 | Complete |
| W2.1 | CI of the demo commit | **Pending** |
| W2.2 | T126 (#89): `328313c` → red run → `2803130` | Complete, the case was added on purpose |
| W2.3 | Test-edit guard, [ADR 0005](../decisions/0005-test-edit-guard.md) | Complete |
| W3.1 | `AGENTS.md` | Complete |
| W3.2 | `77ced37` | Complete |
| W3.3 | Rule on existing tests, #141 | Complete |
| W4.1 | AI-LOG, T134 | Complete |
| W4.2 | Migration V11, #157 | Complete, approval and merge by one person |
| W4.3 | Model API keys and their values | Complete once Hiep writes the "By hand" line |

## W1. One real change

### W1.1 The brief

- **Claim:** the briefs of #81 and #82 set the goal, the limits and the stop rule before the
  assistant started.
- **Open:** [t184-brief-t134.md](t184-brief-t134.md).
- **Command:** `git show HEAD:docs/pa6/t184-brief-t134.md`
- **Point at:** in #81, 0 wrongful deductions in all runs is mandatory and the #78 prompt stays if
  a wrongful one returns; in #82, one wrongful deduction means revert both commits and stop.
- **The rule on tests:** "Never edit an existing test … to make a check pass" was already in
  `AGENTS.md` ([`28a8c53`](https://github.com/tkob-team/LeeTKOB/commit/28a8c53ab24ce8a803992e9a913fe3792d8ac7ea), 2026-11-10). At both starting commits, `08ee51a` and `de8cc06`, it is
  [line 45](https://github.com/tkob-team/LeeTKOB/blob/08ee51a8070d6543f1fa380ed98171db19c27d40/AGENTS.md?plain=1#L45) and `CLAUDE.md` is the one line
  `@AGENTS.md`, which Claude Code loads when a session starts.
  Command: `git show 08ee51a:CLAUDE.md; git show 08ee51a:AGENTS.md | grep -n "existing test"`
- **Weak:** neither brief lists the files the assistant may touch. That the rule was loaded follows
  from the import; the transcripts that would show it are gone. The #78 brief was not found.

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
- **Who decided:** Hiep wrote the stop rule in the #81 brief (09:33 UTC). Claude Code applied it and
  reverted both prompts (10:21). Hiep read the results afterwards and merged #81 (10:43), then
  started one more round with a new stop rule, #82 (10:53).
- **Weak:** the "By hand" line of the #81 entry in `AI-LOG.md` tells this differently. The T184 entry
  corrects it.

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

- **Claim:** hard rules written with the assistant in T73 missed two disguised library sorts; a new
  case made the eval gate red, the pull request was blocked, and the fix changed the checker.
- **Open:** the rules [`afca1de`](https://github.com/tkob-team/LeeTKOB/commit/afca1de2a7796b0d2895444d5a5f03aff5bf2ff2) (T73) → the cases [`328313c`](https://github.com/tkob-team/LeeTKOB/commit/328313c2c41d2912b034326f8287007f36eecec0) ([#89](https://github.com/tkob-team/LeeTKOB/pull/89)) →
  [red run](https://github.com/tkob-team/LeeTKOB/actions/runs/46772159663), [eval job](https://github.com/tkob-team/LeeTKOB/actions/runs/46772159663/job/143088261602) → the fix
  [`2803130`](https://github.com/tkob-team/LeeTKOB/commit/2803130f864923cbf38e331718b1fee340fff433) → [green run](https://github.com/tkob-team/LeeTKOB/actions/runs/46774138084) on `9e658e7`, the last commit of #89.
- **Command:** `git show --stat 328313c 2803130`
- **Checked in the job logs:** `eval/own` recall 8/10 (80.0%, target 90%) before and 10/10 after;
  wrongful deductions 0 in both. The missed pairs were `count-distinct/s06 C1` and `s07 C1`, predicted
  `pass`. The new checker tests [`d2486db`](https://github.com/tkob-team/LeeTKOB/commit/d2486db50a42c829d6e2a2461188e12eecb522b1) come before the fix. Entries:
  [T126](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AI-LOG.md?plain=1#L40), [T73](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AI-LOG.md?plain=1#L424).
- **Say this:** Hoang added the cases on purpose to try the gate. The assistant had already listed
  both gaps as [known weak spots](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AI-LOG.md?plain=1#L432) in T73, so the gate did not discover them. It
  showed that a known gap could not be merged.
- **Weak:** the third case, `s08`, was never red. The `test` job of the red run failed too, on two tests:
  the hard-rule check on `eval/own`, and a count of five solutions in `test_cli.py` that the new
  cases made wrong. [`5416bd3`](https://github.com/tkob-team/LeeTKOB/commit/5416bd355b3267d618bf2a4ee500f8febad21e62) changed that existing assertion to count from the data.
  [`2803130`](https://github.com/tkob-team/LeeTKOB/commit/2803130f864923cbf38e331718b1fee340fff433) also corrects five line numbers in its own new tests. The `BLOCKED` state is recorded
  in `PA4.md` and `AI-LOG.md`; GitHub does not keep it after a merge.

**Second example, if asked:** [`1b6f5a3`](https://github.com/tkob-team/LeeTKOB/commit/1b6f5a3fb0f427b3a29383f4253f2daec302fa26) ([#145](https://github.com/tkob-team/LeeTKOB/pull/145), written by the assistant) moved the focus too
late. [CI on `main`](https://github.com/tkob-team/LeeTKOB/actions/runs/51282557738) failed twice on the same test, 1 of 588
([attempt 1](https://github.com/tkob-team/LeeTKOB/actions/runs/51282557738/job/158413659057),
[attempt 2](https://github.com/tkob-team/LeeTKOB/actions/runs/51282557738/job/158421275484)). [`a6b21c5`](https://github.com/tkob-team/LeeTKOB/commit/a6b21c559847e33f513ae4d8a437c5b54191f0e2) ([#155](https://github.com/tkob-team/LeeTKOB/pull/155)) fixed the
component and no test; [CI of #155](https://github.com/tkob-team/LeeTKOB/actions/runs/51287571738) is green. It is weaker: the failure is
intermittent, CI of #145 was [green](https://github.com/tkob-team/LeeTKOB/actions/runs/51025907072), the red run is on the merge of #154, which did
not touch the frontend, and `AI-LOG.md` says the repeated runs do not prove the fix.

### W2.3 How we stop edits to tests

- **Claim:** CI fails a pull request that edits an existing test or eval file, or skips a test, until
  another team member approves those edits.
- **Open:** [ADR 0005](../decisions/0005-test-edit-guard.md), `scripts/test-edit-guard.mjs`, job
  `test-edits` in `.github/workflows/ci.yml`.
- **Command:** `node --test scripts/test-edit-guard.test.mjs`
- **Seen working:** [#171](https://github.com/tkob-team/LeeTKOB/pull/171), commit
  [`f9b2d3c`](https://github.com/tkob-team/LeeTKOB/commit/f9b2d3c6bfc5e5ce0cd659d32819f522ffd3c407), renames a button and with it six lines in two existing test files.
  [Attempt 1](https://github.com/tkob-team/LeeTKOB/actions/runs/53277431111/attempts/1) is red. ThachHaoo read the lines and approved the pull request;
  [attempt 2](https://github.com/tkob-team/LeeTKOB/actions/runs/53277431111/attempts/2) is green on the same commit.
- **Checked:** replayed on 79 merged pull requests, 16 would have needed an approval.
- **Weak:** the guard is from 2027-01-02, so the edits before it were covered by the written rule
  (W3.3) only. Lines only added to a test are not stopped.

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
  T126 changed one too (W2.2).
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
- **Runtime rule:** [.claude/settings.json, line 20](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/.claude/settings.json?plain=1#L20) asks before the
  Edit tool touches `backend/src/main/resources/db/`.
- **Weak:** that rule covers the Edit tool only. V11 was written through the shell, so it did not
  prompt; the gate that worked was the brief. The same GitHub account opened and merged #157, and its
  only review is an automatic one.

### W4.3 A task not given to the assistant

- **Claim:** Hiep created the model API keys `leetkob-pa4-marking` and `leetkob-dev-runs` and typed
  their values into env files that are not committed. An assistant that can read a key can leak it
  into a prompt, a log or a commit, and the repository is public.
- **Open:** [AI-LOG, Model API keys and their values](https://github.com/tkob-team/LeeTKOB/blob/93618edbfe8a6ceb9ce6455f24a979ec8fa23ebd/AI-LOG.md?plain=1#L1717) (`Tool: none`);
  [AGENTS.md, line 75](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AGENTS.md?plain=1#L75) (never read or edit `.env` or any file holding real
  secrets); [.claude/settings.json, line 29](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/.claude/settings.json?plain=1#L29) (reading and editing
  `.env` is denied).
- **Command:** `git check-ignore -v marking.env .env; git log --all --oneline -- marking.env dev.env .env`
  (the second part prints nothing: none was ever committed)
- **Weak:** the entry was written on 2027-01-01 for earlier work. The [T116 entry](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AI-LOG.md?plain=1#L976) of
  2026-12-01 already says Hiep created the marking key without showing it to the agents. The deny rules
  match files named `.env`, so `marking.env` and `dev.env` are protected by the instruction only. The
  older key `leetkob-pa02` was created by an assistant in the browser ([T12](https://github.com/tkob-team/LeeTKOB/blob/1682d4db3f8b28477cdc79ebe19aece6bf1b4ca7/AI-LOG.md?plain=1#L326)), so do
  not say that we created every key by hand.

## What does not match

1. **Who reverted the #81 prompts** (W1.4): the "By hand" line of the T134 addendum says Hiep approved
   the reverts and blocked a third round. Claude Code reverted them under the stop rule in the brief,
   Hiep read the results afterwards and merged #81, and one more round followed (#82). The old entry is
   unchanged; the T184 entry holds the correction.
2. **The #82 prompt is not today's prompt.** #152 and #154 changed it later ([`47f8396`](https://github.com/tkob-team/LeeTKOB/commit/47f83969b4049c08b53833252f3bef3df2dafdb9),
   [`1330c94`](https://github.com/tkob-team/LeeTKOB/commit/1330c9424e0c12fce0f7791a566bed93923519bb), [`8b3cf83`](https://github.com/tkob-team/LeeTKOB/commit/8b3cf8336aa3072d3a5591f04bba2e0be4e2993c), [`efaeeb7`](https://github.com/tkob-team/LeeTKOB/commit/efaeeb7efbfd85b3de7cea7216e077a1b01b1032)). The verifier still gets no first reason. Show
   `git show ad764ea`, not the current file, and do not present the #82 numbers as current.
3. **T166 draft index** (branch `docs/t166-pa6-self-assessment`, not merged) proposes #141 for W1,
   T134 for W2.2, #124 for W3.2 and other candidates for W4.3. This file uses the later choices.

Everything else listed here matched: every SHA is in `main`, the four `eval-report.txt` files give the
numbers of `AI-LOG.md`, and the commit times leave room for the run times it states.

## Four-minute script

Open the links in this order, in tabs, before the demo.

| Time | Open | Say |
| --- | --- | --- |
| 0:00 | W1.1, the #81 brief | "An eval run had shown one wrong deduction. A second call now has to confirm a violation, and that cost recall. This brief asks to win it back, with the rule set first: no wrongful deduction, or the old prompt stays. The rule on tests comes from AGENTS.md." |
| 0:25 | W1.2, diff from `08ee51a` | "The commit before the handoff. The diff is only this round." |
| 0:35 | W1.4, `50f9ceb`, then `694ebf4` and `0805f7e` | "Two prompts raised recall, up to 37 of 37. Both deducted points wrongly from the same correct solution, in six of six runs. The assistant reverted both under our rule; Hiep read the results and merged." |
| 1:05 | W1.4, `ad764ea` | "One more round. The verifier was repeating a requirement the first call had invented, so it no longer sees that reason." |
| 1:25 | W1.3, CI of #82 and the saved runs | "CI is green. Three runs: no wrongful deduction, recall 35, 36 and 35 of 37. A small gain." |
| 1:45 | W1.5 and W4.1, AI-LOG line 1019 | "The log says what was rejected and why." |
| 1:55 | W2.1 | **Pending:** CI of the demo commit (20 seconds). |
| 2:15 | W2.2, `328313c`, the red run, `2803130` | "Our hard rules missed two disguised sorts. Hoang added them as cases on purpose, to try the gate. Recall fell to 8 of 10 and the pull request was blocked. We fixed the checker, not the labels: 10 of 10." |
| 2:45 | W2.3, job `test-edits` | "CI stops an edit of an existing test until a second person approves it." |
| 3:05 | W3.1 and W3.2, `77ced37` | "Our instruction file. A page never called an endpoint; this line came from that." |
| 3:20 | W3.3, AI-LOG line 1531 | "This rule stopped the assistant from editing six assertions to rename a button." |
| 3:30 | W4.2, AGENTS.md line 69, then `354d562` | "A migration needs a person's approval. Hiep gave it in the brief." |
| 3:45 | W4.3, the AI-LOG entry | "We created these keys and typed their values ourselves. A key the assistant can read can leak, and this repository is public." |

It ends at 4:00. W2.1 is worth 4 of the 40 points and is still empty.
