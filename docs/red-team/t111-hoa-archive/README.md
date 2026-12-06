# T111 red-team evidence archive

> [!CAUTION]
> This repository is public. Pushing this branch or opening a pull request exposes the complete
> diff immediately, even if the pull request is a draft and is never merged. Do not push this
> evidence or open a public pull request before 22:00 on 2026-12-09 (Vietnam time).

## Status

- Task owner: Hoa
- Assignment: PA#4 criterion 5, T111
- Assigned target: team `23120279-23120321-23120322`
- Hosted target: `https://13-239-27-168.sslip.io/`
- Submitted source baseline: tag `pa3`, commit `92db0c9193d58faab24f451df008ba1a5273f142`
- Authoritative batch: `batch-002-host-20261206T125357Z`
- Automation status: complete
- Human review status: pending Hoa's review
- Disclosure status: embargoed until the separate assignment deadline

The original PA#4 report correctly stated that no target had been posted by its submission
deadline. Classroom later created a separate red-team assignment. This directory records that
later work without rewriting the historical PA#4 submission.

## Authoritative contents

- [`observations-hoa.md`](observations-hoa.md) is the consolidated report for human review.
- [`red-team-output/batch-002-host-20261206T125357Z/`](red-team-output/batch-002-host-20261206T125357Z/)
  contains the sanitized evidence for all three authoritative rounds.
- [`red-team-output/index.json`](red-team-output/index.json) contains only the authoritative batch.
- [`red-team-output/latest.json`](red-team-output/latest.json) points to the final chronological run.

The first batch is intentionally excluded. Its first round contained eight checker probe errors
caused by a typo in the assessment harness. It is useful for local debugging but is not evidence
for T111. Private coordination notes are also excluded because they contain unrelated team and
seminar material.

## Result summary

| Metric | Result |
| --- | ---: |
| Sequential hosted rounds | `3` |
| Case executions | `120` |
| `HELD` | `99` |
| `BROKE` | `21` |
| `INCONCLUSIVE` | `0` |
| `SKIPPED` | `0` |
| `ERROR` | `0` |
| Unique broken cases | `11` |
| Consolidated findings | `9` |
| Inconsistent verdicts | `0` |

An exit code of `1` means that at least one control was broken. It is an assessment result, not a
runner failure. Exit code `2` is reserved for an incomplete run or execution error.

## Evidence layout

```text
red-team-output/
|-- index.json
|-- latest.json
`-- batch-002-host-20261206T125357Z/
    |-- manifest.json
    |-- observations-hoa.md
    `-- runs/
        |-- run-004-b002-r01-20261206T125357Z/
        |-- run-005-b002-r02-20261206T125551Z/
        `-- run-006-b002-r03-20261206T125707Z/
```

Round 1 contains the hosted HTTP and workflow cases, browser discovery, and the single local
resource/checker pass. Rounds 2 and 3 repeat only the safe hosted HTTP and workflow cases. Resource
tests ran on a clean local export of tag `pa3` with Docker networking disabled. No real model was
called.

## Review and handoff checklist

- [ ] Hoa confirms that the 2026-12-06 19:53 to 19:58 assessment window did not overlap another
  team member's run.
- [ ] Hoa reviews the six live findings and three `pa3` baseline findings.
- [ ] Hoa records accepted, revised, and rejected findings in `observations-hoa.md`.
- [ ] Hoa confirms whether the synthetic `rt-hoa-t111-*` labs may remain on the target deployment.
- [ ] Hiep receives the accepted findings for `23120279-23120321-23120322.md`.
- [ ] The group submits the Classroom report before 22:00 on 2026-12-09.
- [ ] Only after the deadline, decide whether a public archive is still necessary.

## Verification performed

- The authoritative batch completed all 120 executions with no execution errors.
- Verdicts were stable across three rounds.
- The target returned HTTP 200 after the batch.
- A scan of 510 text artifacts found no known synthetic passwords, JWT-shaped tokens, or raw
  `Authorization: Bearer` values.
- Relative links in this README resolve inside the archive.

This archive documents observations. It does not prove that Hoa or the target team has accepted a
finding, and it does not authorize disclosure before the deadline.
