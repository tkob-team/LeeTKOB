# ADR 0005: Edits of existing tests need another person's approval

Status: accepted (2027-01-02, T165).

`AGENTS.md` forbids editing an existing test, expected output, eval file or label to make a check
pass. Until now nothing checked it. Some edits are right, for example when a contract changes, so
the check asks a second person instead of forbidding every edit.

## Decision

The CI job `test-edits` runs `scripts/test-edit-guard.mjs` on every pull request. The required check
`test` fails with it, so the ruleset of `main` stays as it is.

| Change in the pull request | Needs an approval |
| --- | --- |
| A line of an existing test is changed or removed; a test is deleted or moved | yes |
| A test is switched off in an old or new file (`@Disabled`, `assume…`, `skip`, `xfail`, `only`, `todo`, …) | yes |
| Any change of an existing file in `eval/dev/`, `eval/own/`, or of the guard and its list | yes |
| A new test file, or lines only added to an existing test | no |

The paths and the reviewers are in `.github/test-edit-guard.json`. The guard and the list of the
base branch decide, so a pull request cannot loosen its own check.

The approval is a GitHub review with "Approve" by a listed reviewer who is not the author. It counts
as long as the guarded edits are the ones that person saw: commits elsewhere and a merge of `main`
keep it, another edit of the tests ends it. Line numbers are ignored, white space is not. Every doubt
(unreadable reviews, a missing commit) fails.

After the approval, press "Re-run failed jobs". A review starts no run by itself; a second workflow
would leave a second check with the same name on the commit.

## Why not

- **One required approval for every pull request:** that is T108. It asks for a click on everything
  and does not point at the test edits.
- **A label or a line in the description:** the author, or the author's assistant, can set it.
- **`author_association` of the review:** GitHub reports our members as `CONTRIBUTOR` when their
  membership is private, and anybody can approve a pull request of a public repository.

## Evidence

Replayed on the 79 pull requests merged between 2026-12-01 and 2027-01-02, without their reviews: 16
edit or switch off existing tests and would have needed an approval. The other 63 pass.

## Limits

- Lines only added can weaken a test too (an early `return`), and so can a change of the test
  configuration (`vite.config.ts`, `pom.xml`). The reviewer has to see those.
- The workflow file itself comes from the pull request, so removing the job there removes the check.
  That is visible in the diff.
- The guard knows GitHub accounts. An assistant that uses a reviewer's account passes it.
