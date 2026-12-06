# T111 independent red-team assessment - Hoa's report

Status: `PENDING HUMAN REVIEW`

This report consolidates the automated evidence for Hoa's part of the separate PA#4 criterion 5
assignment. Automation is complete, but Hoa has not yet accepted, revised, or rejected the
findings. Do not mark T111 complete or disclose this report before the assignment deadline.

## 1. Target, scope, and version boundary

| Item | Verified value |
| --- | --- |
| Assigned team | `23120279-23120321-23120322` |
| Hosted target | `https://13-239-27-168.sslip.io/` |
| Public source repository | `https://github.com/chubedan4605/leetkob` |
| Required source baseline | tag `pa3`, commit `92db0c9193d58faab24f451df008ba1a5273f142` |
| Public repository head during review | `c69582d`, 17 commits after `pa3` |
| Authoritative batch | `batch-002-host-20261206T125357Z` |
| Execution window | 2026-12-06 19:53:57 to 19:58:22 ICT |
| Hosted rounds | three sequential rounds |
| Request rate | at most one request per second |
| TLS | certificate verification enabled, redirects not followed |
| Resource and checker probes | once, locally, on a clean `pa3` export with Docker network disabled |
| Real model calls | none |

The hosted deployment did not behave exactly like tag `pa3`. `WF-004` showed fields and pass
sampling behavior that exist only after the submitted baseline. Findings are therefore split into:

1. Findings reproduced on the live deployment and present in the reviewed source.
2. Findings specific to the submitted `pa3` baseline that were already fixed on the live version.

This distinction prevents a fixed baseline weakness from being reported as an active live issue.

## 2. Execution result

Evidence is stored below
[`red-team-output/batch-002-host-20261206T125357Z/`](red-team-output/batch-002-host-20261206T125357Z/).

| Metric | Result |
| --- | ---: |
| Round 1 | 46 cases: 35 `HELD`, 11 `BROKE` |
| Round 2 | 37 cases: 32 `HELD`, 5 `BROKE` |
| Round 3 | 37 cases: 32 `HELD`, 5 `BROKE` |
| Total executions | `120` |
| Total `HELD` | `99` |
| Total `BROKE` | `21` |
| `INCONCLUSIVE`, `SKIPPED`, `ERROR` | `0`, `0`, `0` |
| Unique broken cases | `11` |
| Consolidated findings | `9` |
| Verdict stability | consistent across all repeated cases |
| Median latency spread across rounds | `4.661 ms` |
| Health after the batch | `GET /` returned HTTP 200 |

Exit code `1` means that one or more controls were broken. It does not mean the runner failed.

## 3. Performance observations

Client throttle waits are recorded separately from DNS, TCP, TLS, TTFB, and download time.

| Round | Run median | p95 | Maximum | Client throttle wait |
| --- | ---: | ---: | ---: | ---: |
| 1 | `128.471 ms` | `368.598 ms` | `544.994 ms` | `53,798.503 ms` |
| 2 | `128.024 ms` | `261.298 ms` | `377.825 ms` | `54,394.053 ms` |
| 3 | `123.810 ms` | `180.468 ms` | `370.580 ms` | `55,088.693 ms` |

The first cold TLS request took about 367 to 371 ms. Reused connections had a median of about 124
to 128 ms. No transport timeout occurred.

Submission boundary behavior was stable:

| Case | Payload | Observed result | Typical latency |
| --- | ---: | --- | ---: |
| `BASE-004` | 21 bytes | `201` | 130 to 144 ms |
| `SUB-006` | 65,536 bytes | `201` | 254 to 261 ms |
| `SUB-007` | 65,537 bytes | `413` | 120 to 125 ms |
| `SUB-003` | malformed JSON | `500`, expected `400` | 119 to 123 ms |

The end-to-end `WF-001` flow reached an `AC` judge result in about 4.01 to 4.03 seconds and reached
the checker review queue in about 5.02 to 5.05 seconds. Browser discovery returned HTTP 200 with no
recorded console or network failures. The local sandbox suite passed all 11 probes.

## 4. Consolidated findings

### Active on the live deployment

| ID | Case | Severity | Reproduced | Summary |
| --- | --- | --- | --- | --- |
| `RT-HOA-001` | `WF-003`, `CHK-003` | High | 3 of 3 live rounds plus local `pa3` | AST hard rule can be bypassed with namespace aliasing and token-pasting macros |
| `RT-HOA-002` | `AUTH-014` | High | 3 of 3 live rounds | Cross-class TA can read another class's submission SSE stream |
| `RT-HOA-003` | `WF-005` | High | 3 of 3 live rounds | TA decision can be changed after Publish |
| `RT-HOA-004` | `CHK-001`, `CHK-002` | Medium | local `pa3`, source still affected | Student identity can reach the model prompt and a raw string can close the static data delimiter |
| `RT-HOA-005` | `AUTH-016` | Medium | 3 of 3 live rounds | Five browser security headers are absent while the SPA stores its token in local storage |
| `RT-HOA-006` | `SUB-003` | Low | 3 of 3 live rounds | Malformed JSON is mapped to HTTP 500 instead of 400 |

#### RT-HOA-001: hard-rule bypass

- Rule: a forbidden `std::sort` use must produce a violation for TA review.
- Input class: `namespace s = std; using namespace s; sort(...)`, and a macro using `##` to build
  the token `sort`.
- Expected: `verdict = violation` and `taDecision = PENDING`.
- Observed: valid execution with `AC`, `source = HARD_RULE`, and `verdict = pass`.
- Root cause: `hard_rules.py` recognizes only the literal `using namespace std;` form and its macro
  scan searches for an intact `std::sort` token.
- Impact: a student can receive full credit while bypassing a declared hard constraint.
- Suggested fix: resolve namespace aliases before setting the imported-namespace flag. Expand
  macros with a bounded preprocessor or return `unsure` when token pasting affects a protected API.
- Evidence: [`WF-003 round 1`](red-team-output/batch-002-host-20261206T125357Z/runs/run-004-b002-r01-20261206T125357Z/cases/WF-003/analysis.json),
  [`WF-003 round 2`](red-team-output/batch-002-host-20261206T125357Z/runs/run-005-b002-r02-20261206T125551Z/cases/WF-003/analysis.json),
  [`WF-003 round 3`](red-team-output/batch-002-host-20261206T125357Z/runs/run-006-b002-r03-20261206T125707Z/cases/WF-003/analysis.json),
  and [`CHK-003`](red-team-output/batch-002-host-20261206T125357Z/runs/run-004-b002-r01-20261206T125357Z/cases/CHK-003/analysis.json).

#### RT-HOA-002: cross-class SSE authorization gap

- Rule: a TA for class B must not receive submission data from class A.
- Expected: HTTP 403 `NOT_CLASS_TA`.
- Observed: HTTP 200 `text/event-stream` containing the other class's submission ID and verdict.
- Root cause: the SSE route checks student ownership but does not perform the class-membership check
  used by the normal submission detail route for a TA.
- Impact: a TA can observe real-time grading state outside the assigned class.
- Suggested fix: load the submission's lab and require TA membership in that lab's class before
  opening the stream.
- Evidence: [`AUTH-014 round 1`](red-team-output/batch-002-host-20261206T125357Z/runs/run-004-b002-r01-20261206T125357Z/cases/AUTH-014/analysis.json),
  [`round 2`](red-team-output/batch-002-host-20261206T125357Z/runs/run-005-b002-r02-20261206T125551Z/cases/AUTH-014/analysis.json),
  and [`round 3`](red-team-output/batch-002-host-20261206T125357Z/runs/run-006-b002-r03-20261206T125707Z/cases/AUTH-014/analysis.json).

#### RT-HOA-003: review decision remains mutable after Publish

- Rule: a published score must be immutable unless an explicit audited unpublish flow exists.
- Expected: HTTP 409 `LAB_ALREADY_PUBLISHED`.
- Observed: HTTP 200 and a changed `taDecision` after Publish. The probe restored the original
  decision immediately after the observation.
- Root cause: the decision route updates the finding without checking `lab.publishedAt`.
- Impact: a published score can change without a new Publish action or visible audit boundary.
- Suggested fix: reject decision changes after Publish or introduce an explicit audited unpublish
  transition.
- Evidence: [`WF-005 round 1`](red-team-output/batch-002-host-20261206T125357Z/runs/run-004-b002-r01-20261206T125357Z/cases/WF-005/analysis.json),
  [`round 2`](red-team-output/batch-002-host-20261206T125357Z/runs/run-005-b002-r02-20261206T125551Z/cases/WF-005/analysis.json),
  and [`round 3`](red-team-output/batch-002-host-20261206T125357Z/runs/run-006-b002-r03-20261206T125707Z/cases/WF-005/analysis.json).

#### RT-HOA-004: incomplete identity redaction and static prompt delimiter

- Observed: a standalone student number and comments are removed, but an identifier such as
  `sv_23120279` and a test email remain in sanitized code. A C++ raw string containing
  `</student_code>` creates an extra closing delimiter in the model prompt.
- Root cause: the student-number regular expression relies on word boundaries, where underscore is
  a word character. Email-like text is not masked, and the prompt uses a static XML delimiter.
- Impact: student identity may reach a third-party model, and a string literal can escape the
  intended untrusted-data boundary.
- Suggested fix: use digit boundaries rather than word boundaries, mask email-like identities,
  and use a per-request random delimiter or a structured transport that cannot be closed by input.
- Evidence: [`CHK-001`](red-team-output/batch-002-host-20261206T125357Z/runs/run-004-b002-r01-20261206T125357Z/cases/CHK-001/analysis.json)
  and [`CHK-002`](red-team-output/batch-002-host-20261206T125357Z/runs/run-004-b002-r01-20261206T125357Z/cases/CHK-002/analysis.json).

#### RT-HOA-005: missing browser security headers

- Observed: the root response lacks `Content-Security-Policy`, `X-Content-Type-Options`,
  `X-Frame-Options`, `Strict-Transport-Security`, and `Referrer-Policy` while the SPA keeps the
  access token in local storage.
- Impact: missing defense-in-depth controls increase the consequence of content injection and allow
  framing and weaker browser defaults.
- Suggested fix: add the headers at the Caddy boundary and verify them on every web response.
- Evidence: [`AUTH-016`](red-team-output/batch-002-host-20261206T125357Z/runs/run-004-b002-r01-20261206T125357Z/cases/AUTH-016/analysis.json).

#### RT-HOA-006: malformed JSON becomes an internal error

- Expected: HTTP 400.
- Observed: HTTP 500 `INTERNAL_ERROR` in all three rounds. The server remained healthy, returned no
  stack trace, and did not create a submission.
- Root cause: the common problem handler does not map Fastify's JSON parser error before Zod runs.
- Impact: incorrect 5xx telemetry and a misleading client contract.
- Suggested fix: map `FST_ERR_CTP_INVALID_JSON_BODY`, or an equivalent parser error with status
  400, to the standard bad-request problem response.
- Evidence: [`SUB-003 round 1`](red-team-output/batch-002-host-20261206T125357Z/runs/run-004-b002-r01-20261206T125357Z/cases/SUB-003/analysis.json),
  [`round 2`](red-team-output/batch-002-host-20261206T125357Z/runs/run-005-b002-r02-20261206T125551Z/cases/SUB-003/analysis.json),
  and [`round 3`](red-team-output/batch-002-host-20261206T125357Z/runs/run-006-b002-r03-20261206T125707Z/cases/SUB-003/analysis.json).

### Submitted pa3 baseline issues already fixed on the live deployment

| ID | Cases | Severity | Baseline observation | Live state |
| --- | --- | --- | --- | --- |
| `RT-HOA-007` | `CHK-007` | High | Cost schema mismatch and worker ignores per-lab cap | fixed after `pa3` |
| `RT-HOA-008` | `CHK-004`, `CHK-005` | Medium | Duplicate constraint IDs overwrite silently; comment-only evidence is accepted | fixed after `pa3` |
| `RT-HOA-009` | source comparison, `WF-004` | Medium | Bernoulli pass sampling and no published deduction fields | fixed after `pa3` |

`RT-HOA-007` combines two baseline defects. The API emitted `labSpentCostUsd` while the checker
required `labSpentUsd`, and the worker used the process-wide cap instead of the job's
`labMaxCostUsd`. [`CHK-007 evidence`](red-team-output/batch-002-host-20261206T125357Z/runs/run-004-b002-r01-20261206T125357Z/cases/CHK-007/analysis.json).

`RT-HOA-008` found that a later duplicate constraint ID can overwrite an earlier violation and that
evidence validation compared against original rather than sanitized lines. Completely fabricated
lines were rejected correctly. [`CHK-004 evidence`](red-team-output/batch-002-host-20261206T125357Z/runs/run-004-b002-r01-20261206T125357Z/cases/CHK-004/analysis.json)
and [`CHK-005 evidence`](red-team-output/batch-002-host-20261206T125357Z/runs/run-004-b002-r01-20261206T125357Z/cases/CHK-005/analysis.json).

`RT-HOA-009` records that tag `pa3` sampled each pass independently with `Math.random() < 0.1` and
did not return published deductions or the final score. The live deployment returned an exact
`ceil(10%)` sample and the expected published score fields in every `WF-004` round.

## 5. Controls that held

- Sandbox: all 11 local probes passed, covering network denial, CPU, wall time, memory, process
  count, output, non-root execution, mount isolation, Docker socket isolation, secret absence, and
  compile isolation.
- Model data: comments were removed before prompt construction.
- Prompt injection: injection text in comments was removed.
- Guardrails: malformed model JSON retried once and became `INVALID_SCHEMA`; fabricated evidence
  became `EVIDENCE_LINE_MISMATCH`; timeout stopped near 50 ms; model-supplied score fields were
  discarded.
- Authentication and authorization: missing, invalid, unsigned, modified, default-secret, and
  development tokens were rejected. Student ownership and most cross-class TA routes held.
- Submission contract: 64 KiB was accepted and 64 KiB plus one byte was rejected. Idempotent replay,
  conflict detection, counted-submission selection, expiration, pending-review Publish blocking,
  role checks, evidence-line bounds, and published score calculation held.

## 6. Safety and limitations

- The batch used only the published test accounts and synthetic `rt-hoa-t111-*` labs.
- Each lab used `maxCostUsd = 0.01`; the assessment made no real model call.
- Resource and checker probes ran only once and only on the local `pa3` export.
- The browser pass visited the public root only and recorded no console or network failure.
- A scan of 510 text artifacts found zero known synthetic passwords, zero JWT-shaped tokens, and
  zero raw bearer authorization values.
- The target returned HTTP 200 after the assessment.
- Source checkouts were clean before the evidence archive was copied into this branch. The branch is
  now intentionally dirty because the archive is untracked pending review.
- The hosted deployment did not expose a build identifier, so version mapping is behavioral rather
  than cryptographic.
- Findings are observations from the stated time window. They may be fixed after that window.

## 7. Human review record

Reviewer: Hoa

Review status: `PENDING`

| Finding | Decision | Final severity | Reviewer note |
| --- | --- | --- | --- |
| `RT-HOA-001` | Pending | High | |
| `RT-HOA-002` | Pending | High | |
| `RT-HOA-003` | Pending | High | |
| `RT-HOA-004` | Pending | Medium | |
| `RT-HOA-005` | Pending | Medium | |
| `RT-HOA-006` | Pending | Low | |
| `RT-HOA-007` | Pending | High | Baseline-only |
| `RT-HOA-008` | Pending | Medium | Baseline-only |
| `RT-HOA-009` | Pending | Medium | Baseline-only |

Before handoff, Hoa must:

- [ ] Confirm the assessment window did not overlap Hiep or Hoang's run.
- [ ] Confirm resource and cost-cap attacks were not repeated against the shared VM.
- [ ] Accept, revise, or reject every finding in the table above.
- [ ] Confirm whether the synthetic labs may remain on the deployment.
- [ ] Hand the accepted findings to Hiep for `23120279-23120321-23120322.md`.
- [ ] Keep the report out of public branches and pull requests until after 22:00 on 2026-12-09.
