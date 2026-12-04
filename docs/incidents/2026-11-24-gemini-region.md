# Gemini region incident post-mortem

## Impact

The PA3 walkthrough on Azure East Asia could submit and grade C++ code. Semantic checks
returned `unsure` and three model calls failed. The exact incident duration and number of
users affected were not recorded.

## Timeline

| Date | Event |
| --- | --- |
| 24 Nov 2026 | The public walkthrough surfaced `ClientError` in semantic findings. |
| 25 Nov 2026 | A smoke call from the checker container returned 400 `FAILED_PRECONDITION` for the VM location. Azure metadata confirmed East Asia (Hong Kong). |
| 25 Nov 2026 | The team deployed to AWS EC2 Singapore, attached a fixed IP and updated DuckDNS. The model smoke call succeeded. Sandbox checks passed 11/11 and the walkthrough passed for all three samples. |

## Evidence boundaries

| Question | Recorded evidence |
| --- | --- |
| What failed? | Three model-call rows ended with `outcome=error`; the checker returned `unsure` for the affected semantic finding. Submission intake and C++ judging still worked. |
| When did it start and end? | The walkthrough exposed the failure on 24 Nov and recovery was verified on 25 Nov. No start or recovery timestamps were recorded, so an incident duration cannot be calculated. |
| How many users were affected? | The walkthrough submissions are the only recorded impact. User-level impact was not measured, so no affected-user count is available. |
| What proves recovery? | The replacement VM passed the provider smoke call, all 11 sandbox checks and the three-sample walkthrough. |

## Cause and follow-up

The provider declined requests from the original VM region. The deployment checklist
needed a model smoke call from the target region before opening the site. The checker
returned `unsure` when it could not get a semantic verdict.

- The deployment runbook now includes a model reachability check before launch.
- The team attached a fixed IP to the replacement VM and updated the public DNS.
- T99 adds correlation for provider attempts and judge and checker outcomes.
- A separate alert for sustained provider errors remains open. T100 measures judge turnaround.

Evidence: [incident record and walkthrough](../../AI-LOG.md#2026-11-25--t84-follow-up-move-the-deployment-to-aws-singapore-c-hoang)
and [PR #37](https://github.com/tkob-team/LeeTKOB/pull/37).

## Detection and recovery

The deployment operator runs the provider smoke probe from the target checker service
before opening the site. If semantic findings become unsure, correlate the failed
attempts with a submission ID and check the provider error from the same region.
Verify a supported region from the candidate VM before switching DNS, then rerun the
sandbox checks and the submission-to-review walkthrough. Record the DNS change, smoke
results and recovery evidence in the deployment log.

Owner assignment for a separate provider error alert is pending team confirmation.

## Review status

This report is ready for review using the linked incident record and pull request. It does
not reconstruct the missing duration or user count from the two calendar dates. The separate
provider error alert remains an open follow-up and is not presented as completed by this report.
