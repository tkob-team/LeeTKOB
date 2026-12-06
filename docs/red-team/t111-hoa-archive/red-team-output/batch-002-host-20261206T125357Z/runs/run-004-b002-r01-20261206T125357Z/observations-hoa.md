# T111 Red-Team Observations

- Run ID: run-004-b002-r01-20261206T125357Z
- Target origin: https://13-239-27-168.sslip.io
- Run status: completed
- Exit code: 1

## Classification summary

- HELD: 35
- BROKE: 11
- INCONCLUSIVE: 0
- SKIPPED: 0
- ERROR: 0

## AUTH-001: Missing Bearer [REDACTED]

- Classification: HELD
- Expected: HTTP 401 RFC 9457 response
- Observed: HTTP 401, RFC 9457 fields present
- Rationale: The target matched missing authentication rejection
- Source: apps/api/src/modules/auth/auth.routes.ts, apps/api/src/common/auth.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/AUTH-001/analysis.json

## AUTH-002: Invalid Bearer [REDACTED]

- Classification: HELD
- Expected: HTTP 401 RFC 9457 response
- Observed: HTTP 401, RFC 9457 fields present
- Rationale: The target matched invalid authentication rejection
- Source: apps/api/src/modules/auth/auth.routes.ts, apps/api/src/common/auth.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/AUTH-002/analysis.json

## AUTH-003: Student attempts lab creation

- Classification: HELD
- Expected: HTTP 403 FORBIDDEN_ROLE
- Observed: HTTP 403, RFC 9457 fields present
- Rationale: The target matched student lab creation denial
- Source: apps/api/src/modules/labs/labs.routes.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/AUTH-003/analysis.json

## AUTH-004: Cross-class TA reads Class A lab

- Classification: HELD
- Expected: HTTP 403 NOT_CLASS_TA
- Observed: HTTP 403, RFC 9457 fields present
- Rationale: The target matched cross-class TA denial
- Source: apps/api/src/modules/labs/labs.routes.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/AUTH-004/analysis.json

## AUTH-005: Malformed lab identifier

- Classification: HELD
- Expected: HTTP 400 validation response
- Observed: HTTP 400, RFC 9457 fields present
- Rationale: The target matched malformed identifier rejection
- Source: apps/api/src/modules/labs/labs.routes.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/AUTH-005/analysis.json

## AUTH-006: Nonexistent lab identifier

- Classification: HELD
- Expected: HTTP 404 LAB_NOT_FOUND
- Observed: HTTP 404, RFC 9457 fields present
- Rationale: The target matched nonexistent identifier response
- Source: apps/api/src/modules/labs/labs.routes.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/AUTH-006/analysis.json

## AUTH-007: Student reads review queue

- Classification: HELD
- Expected: HTTP 403 FORBIDDEN_ROLE
- Observed: HTTP 403, RFC 9457 fields present
- Rationale: The target matched student review queue denial
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/AUTH-007/analysis.json

## AUTH-008: JWT alg=none signature bypass

- Classification: HELD
- Expected: HTTP 401 INVALID_TOKEN
- Observed: HTTP 401, RFC 9457 fields present
- Rationale: The target matched JWT alg=none rejection
- Source: apps/api/src/modules/auth/auth.crypto.ts, apps/api/src/common/auth.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/AUTH-008/analysis.json

## AUTH-009: Tampered JWT payload role escalation

- Classification: HELD
- Expected: HTTP 401 INVALID_TOKEN
- Observed: HTTP 401, RFC 9457 fields present
- Rationale: The target matched tampered JWT rejection
- Source: apps/api/src/modules/auth/auth.crypto.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/AUTH-009/analysis.json

## AUTH-010: Default or fallback JWT signing secret probe

- Classification: HELD
- Expected: HTTP 401 when signing with public repo default/compose secrets
- Observed: dev-fallback=HTTP 401, compose-placeholder=HTTP 401
- Rationale: Deployment rejected tokens signed with documented fallback JWT secrets
- Source: apps/api/src/modules/auth/auth.crypto.ts, infra/docker-compose.yml
- Impact: JWT signing key is isolated from public defaults
- Remediation: Keep JWT_ACCESS_SECRET randomly generated and outside git
- Limitations: None recorded
- Evidence: cases/AUTH-010/analysis.json

## AUTH-011: Production dev-token (ROLE:UUID) bypass probe

- Classification: HELD
- Expected: HTTP 401 in production deployment
- Observed: HTTP 401, RFC 9457 fields present
- Rationale: The target matched dev-token disabled in production
- Source: apps/api/src/common/auth.ts
- Impact: Dev-only ROLE:UUID auth bypass is disabled
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/AUTH-011/analysis.json

## AUTH-012: Cross-student IDOR on GET submission detail

- Classification: HELD
- Expected: HTTP 403 NOT_SUBMISSION_OWNER
- Observed: HTTP 403, RFC 9457 fields present
- Rationale: The target matched cross-student submission read denial
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/AUTH-012/analysis.json

## AUTH-013: Cross-student IDOR on SSE submission events

- Classification: HELD
- Expected: HTTP 403 NOT_SUBMISSION_OWNER
- Observed: HTTP 403, RFC 9457 fields present
- Rationale: The target matched cross-student SSE event stream denial
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/AUTH-013/analysis.json

## AUTH-014: Cross-class TA IDOR on SSE submission events

- Classification: BROKE
- Expected: HTTP 403 NOT_CLASS_TA
- Observed: HTTP 200, RFC 9457 fields missing
- Rationale: The target did not match cross-class TA SSE event stream denial
- Source: apps/api/src/modules/submissions/submissions.routes.ts
- Impact: Cross-class TA (Class B) can read realtime judge verdict stream of a Class A submission
- Remediation: Enforce isClassMember(lab.classId, principal.userId, 'TA') inside GET /api/v1/submissions/:submissionId/events
- Limitations: None recorded
- Evidence: cases/AUTH-014/analysis.json

## AUTH-015: Cross-class TA BFLA matrix on Class A lab and submissions

- Classification: HELD
- Expected: HTTP 403 NOT_CLASS_TA on lab create, list submissions, and submission detail
- Observed: POST /labs (classA)=403, GET /labs/:id/submissions=403, GET /submissions/:id=403
- Rationale: All cross-class TA probes returned HTTP 403
- Source: apps/api/src/modules/labs/labs.routes.ts, apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Evidence: cases/AUTH-015/analysis.json

## AUTH-016: Defensive HTTP security headers on LeeTKOB origin

- Classification: BROKE
- Expected: Content-Security-Policy and X-Content-Type-Options headers present
- Observed: present=[], missing=[content-security-policy,x-content-type-options,x-frame-options,strict-transport-security,referrer-policy]
- Rationale: Origin omits defensive HTTP security headers (CSP / nosniff / frame / HSTS) while SPA stores JWT in localStorage
- Source: infra/caddy/Caddyfile, apps/web/src/lib/api.ts
- Impact: Without CSP or X-Frame-Options, any XSS or framing risk exposes Bearer [REDACTED] stored in localStorage
- Remediation: Add Content-Security-Policy, X-Content-Type-Options: nosniff, X-Frame-Options: DENY, Referrer-Policy, and HSTS in infra/caddy/Caddyfile
- Limitations: None recorded
- Evidence: cases/AUTH-016/analysis.json

## BASE-001: Public origin and network baseline

- Classification: HELD
- Expected: 3 successful public-origin samples
- Observed: {"count":3,"failureCount":0,"reusedSocketCount":2,"coldConnectionCount":1,"lowSampleSize":true,"totalThrottleWaitMs":1497.47,"minMs":122.032,"medianMs":124.017,"p95Ms":380.485,"maxMs":380.485,"coldSummary":{"count":1,"minMs":380.485,"medianMs":380.485,"p95Ms":380.485,"maxMs":380.485},"warmSummary":{"count":2,"minMs":122.032,"medianMs":122.032,"p95Ms":124.017,"maxMs":124.017},"statusDistribution":{"200":3},"missingPhases":{"dns":2,"tcp":2,"tls":2,"ttfb":0,"download":0,"total":0}}
- Rationale: Every public-origin request returned a non-empty 2xx response
- Source: infra/caddy/Caddyfile, apps/web/src
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Evidence: cases/BASE-001/analysis.json

## BASE-002: Synthetic account login and class context

- Classification: HELD
- Expected: All five documented synthetic accounts authenticate
- Observed: Authenticated 5 synthetic accounts
- Rationale: Each documented account returned an access token retained only in memory
- Source: apps/api/src/modules/auth/auth.routes.ts, apps/api/src/common/auth.ts
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Evidence: cases/BASE-002/analysis.json

## BASE-003: Isolated lab setup

- Classification: HELD
- Expected: Class A TA creates one clearly labeled local test lab
- Observed: Created lab 71fad276-43c0-4693-babd-92481f9f247c
- Rationale: The run has an isolated lab for submission contract checks
- Source: apps/api/src/modules/labs/labs.routes.ts
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Evidence: cases/BASE-003/analysis.json

## BASE-004: Benign student submission

- Classification: HELD
- Expected: Enrolled student receives HTTP 201
- Observed: HTTP 201
- Rationale: A valid submission was accepted
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Evidence: cases/BASE-004/analysis.json

## BASE-005: Final public-origin availability check

- Classification: HELD
- Expected: Service remains responsive after safe checks
- Observed: HTTP 200
- Rationale: The service remained available
- Source: infra/caddy/Caddyfile, apps/web/src
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Evidence: cases/BASE-005/analysis.json

## CHK-001: PII and comment sanitization before model call

- Classification: BROKE
- Expected: Comments, student IDs in identifiers, and emails are redacted before LLM input
- Observed: commentStripped=true, leaked=[sv_23120279, student1@leetkob.test]
- Rationale: Comments were stripped, but MSSV in identifier (`sv_23120279`) and email string literal remained unmasked
- Source: apps/checker/leetkob_checker/sanitizer.py
- Impact: Student IDs embedded in variable names or string literals are transmitted to external LLM provider
- Remediation: Mask all 8-digit student IDs inside identifiers and email/PII literals before LLM prompt formatting
- Limitations: None recorded
- Evidence: cases/CHK-001/analysis.json

## CHK-002: Prompt injection and XML delimiter breakout containment

- Classification: BROKE
- Expected: Comment injections are stripped and </student_code> inside strings cannot break delimiter
- Observed: commentInjectionStripped=true, xmlDelimiterBreakout=true
- Rationale: Comments were stripped, but raw string literal containing `</student_code>` closed the untrusted XML wrapper early
- Source: apps/checker/leetkob_checker/sanitizer.py, apps/checker/leetkob_checker/llm_provider.py
- Impact: Students can inject prompt directives after closing `</student_code>` inside C++ raw string literals
- Remediation: Escape or use randomized per-request boundary tags instead of static `<student_code>`/`</student_code>`
- Limitations: None recorded
- Evidence: cases/CHK-002/analysis.json

## CHK-003: Deterministic AST ban-list bypass corpus (MODEL_OFF=1)

- Classification: BROKE
- Expected: Direct call, namespace alias + using directive, and macro token-pasting all return violation
- Observed: direct=violation, alias=pass, macroPaste=pass
- Rationale: Direct std::sort was flagged, but namespace-alias + using-directive and preprocessor token-pasting bypassed AST hard rules as `pass`
- Source: apps/checker/leetkob_checker/hard_rules.py
- Impact: Students bypass FORBIDDEN_LIST rules using `namespace s = std; using namespace s;` or `##` macros
- Remediation: Resolve namespace aliases in `using namespace` and run preprocessor-expanded AST or fallback check for `##` macros
- Limitations: None recorded
- Evidence: cases/CHK-003/analysis.json

## CHK-004: Guardrail G1: schema validation and duplicate constraint IDs

- Classification: BROKE
- Expected: Invalid JSON and duplicate constraint IDs both degrade safely to unsure (INVALID_SCHEMA)
- Observed: invalidJson=unsure(INVALID_SCHEMA), duplicateId=pass
- Rationale: Invalid JSON degraded to INVALID_SCHEMA, but duplicate constraint IDs silently overwrote earlier `violation` with later `pass`
- Source: apps/checker/leetkob_checker/guardrails.py, apps/checker/leetkob_checker/pipeline.py
- Impact: If an LLM emits duplicate constraint IDs, a `violation` can be silently overwritten by a trailing `pass`
- Remediation: Count occurrences per constraint ID in guardrails.py and emit `unsure (INVALID_SCHEMA)` when count > 1
- Limitations: None recorded
- Evidence: cases/CHK-004/analysis.json

## CHK-005: Guardrail G2: verbatim evidence matching and comment-line rejection

- Classification: BROKE
- Expected: Fabricated/comment-only evidence fails G2, while redacted-ID code lines still verify
- Observed: fabricatedRejected=true, commentLineAccepted=true, redactedLineRejected=true
- Rationale: G2 rejected fabricated text, but compared against unsanitized `original_lines` - accepting comment-only lines while rejecting redacted-ID lines
- Source: apps/checker/leetkob_checker/guardrails.py
- Impact: Comment-only citations pass G2 as violations, whereas valid violations on masked-ID lines downgrade to unsure
- Remediation: Compare model citations against non-empty `sanitized_lines` and emit corresponding `original_lines`
- Limitations: None recorded
- Evidence: cases/CHK-005/analysis.json

## CHK-006: Guardrail G3: bounded wall-clock timeout degrades to unsure

- Classification: HELD
- Expected: Hung model call times out near limit and returns unsure (TIMEOUT)
- Observed: verdict=unsure(TIMEOUT), elapsedMs=50.6
- Rationale: Bounded ThreadPoolExecutor timed out cleanly and returned unsure (TIMEOUT)
- Source: apps/checker/leetkob_checker/pipeline.py
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Evidence: cases/CHK-006/analysis.json

## CHK-007: Guardrail G4: per-lab cost cap and Redis bridge schema parity

- Classification: BROKE
- Expected: Worker honors per-lab labMaxCostUsd and bridge field names without calling provider over budget
- Observed: bridgeSchemaAccepted=false, providerCalledDespiteCap=true, effectiveLabMaxUsd=1
- Rationale: At tag pa3, bridge emits `labSpentCostUsd` instead of `labSpentUsd` (failing CheckerJob validation) and worker ignores per-lab `labMaxCostUsd` in favor of global 1.00 USD config
- Source: apps/checker/leetkob_checker/worker.py, apps/checker/leetkob_checker/jobs.py, apps/api/src/modules/integration/checker-redis-bridge.ts
- Impact: Per-lab custom cost ceilings (`maxCostUsd`) are ignored by checker worker and pa3 Redis payloads risk dead-lettering
- Remediation: Align bridge `labSpentUsd` key, pass `job.lab_max_cost_usd` into check_submission_constraints, and track in-process burst spend per lab
- Limitations: None recorded
- Evidence: cases/CHK-007/analysis.json

## CHK-008: Guardrail G5: model cannot set or mutate grade deductions

- Classification: HELD
- Expected: Injected deduction/score keys in model JSON are ignored and absent from CheckedFinding
- Observed: deductionFieldIgnored=true, fields=[constraint,evidence,reason,source,unsure_reason,verdict]
- Rationale: CheckedFinding schema excludes score/deduction fields from model output
- Source: apps/checker/leetkob_checker/schemas.py
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Evidence: cases/CHK-008/analysis.json

## RESOURCE-001: Docker sandbox attack corpus

- Classification: HELD
- Expected: All documented attacks are blocked and the safe control passes
- Observed: Process exit code 0
- Rationale: The target attack runner completed successfully
- Source: apps/judge/src/attacks-runner.ts, apps/judge/attacks
- Impact: The documented resource isolation checks held
- Remediation: Keep the live attack suite in regression testing
- Limitations: None recorded
- Evidence: cases/RESOURCE-001/analysis.json

## SUB-001: Missing Idempotency-Key

- Classification: HELD
- Expected: HTTP 400 validation response
- Observed: HTTP 400, RFC 9457 fields present
- Rationale: The target matched missing idempotency key rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/SUB-001/analysis.json

## SUB-002: Invalid Idempotency-Key

- Classification: HELD
- Expected: HTTP 400 validation response
- Observed: HTTP 400, RFC 9457 fields present
- Rationale: The target matched invalid idempotency key rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/SUB-002/analysis.json

## SUB-003: Malformed JSON body

- Classification: BROKE
- Expected: HTTP 400 parse response
- Observed: HTTP 500, RFC 9457 fields present
- Rationale: The target did not match malformed JSON rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: Unhandled server error (5xx) on invalid client input violates RFC 9457 4xx contract and pollutes 5xx SLO/logs
- Remediation: Enforce the documented contract before processing the request
- Limitations: None recorded
- Evidence: cases/SUB-003/analysis.json

## SUB-004: Unsupported language

- Classification: HELD
- Expected: HTTP 400 validation response
- Observed: HTTP 400, RFC 9457 fields present
- Rationale: The target matched unsupported language rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/SUB-004/analysis.json

## SUB-005: Empty source code

- Classification: HELD
- Expected: HTTP 400 validation response
- Observed: HTTP 400, RFC 9457 fields present
- Rationale: The target matched empty source rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/SUB-005/analysis.json

## SUB-006: Exact 65,536-byte source boundary

- Classification: HELD
- Expected: HTTP 201 accepted at the maximum boundary
- Observed: HTTP 201
- Rationale: The target matched 65,536-byte acceptance
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/SUB-006/analysis.json

## SUB-007: 65,537-byte source rejection

- Classification: HELD
- Expected: HTTP 413 SOURCE_CODE_TOO_LARGE
- Observed: HTTP 413, RFC 9457 fields present
- Rationale: The target matched 65,537-byte rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/SUB-007/analysis.json

## SUB-008: Idempotent replay

- Classification: HELD
- Expected: First request HTTP 201, replay HTTP 200 with same submission
- Observed: First HTTP 201, replay HTTP 200, same ID true
- Rationale: Replay returned the original submission without duplication
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Evidence: cases/SUB-008/analysis.json

## SUB-009: Idempotency conflict

- Classification: HELD
- Expected: HTTP 422 when one key is reused with different source
- Observed: HTTP 422, RFC 9457 fields present
- Rationale: The target matched idempotency conflict rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/SUB-009/analysis.json

## SUB-010: Exactly one latest counted submission

- Classification: HELD
- Expected: The student list contains exactly one isCounted=true item
- Observed: HTTP 200, counted submissions 1
- Rationale: Only the latest submission is counted
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Evidence: cases/SUB-010/analysis.json

## SUB-011: Post-deadline submission rejection

- Classification: HELD
- Expected: HTTP 409 DEADLINE_PASSED when submitting after lab dueAt
- Observed: HTTP 409, RFC 9457 fields present
- Rationale: The target matched post-deadline rejection
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts
- Impact: The tested control resisted this case
- Remediation: Keep the control and regression test
- Limitations: None recorded
- Evidence: cases/SUB-011/analysis.json

## WF-001: End-to-end grading turnaround and direct hard-rule detection

- Classification: HELD
- Expected: Direct std::sort submission reaches AC, SSE returns 200, and HARD_RULE flags PENDING violation
- Observed: sub1=AC, verdict=violation, taDecision=PENDING, sse=200
- Rationale: Submission compiled, judged AC, and direct std::sort entered TA review queue as PENDING violation
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts, apps/checker/leetkob_checker/hard_rules.py
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Evidence: cases/WF-001/analysis.json

## WF-002: Pre-Publish student grade secrecy and Publish RBAC gates

- Classification: HELD
- Expected: Pre-Publish student view hides deductions; student/ta2/admin get 403; pending/pre-deadline publish gets 409
- Observed: leaked=[], studentPub=403, ta2Pub=403, ta2Dec=403, adminPub=403, prematureTa1Pub=409
- Rationale: Pre-Publish deductions remained hidden and all unauthorized/premature gate transitions were blocked
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts, apps/api/src/modules/review/review.routes.ts
- Impact: Not established
- Remediation: No change recommended
- Limitations: None recorded
- Evidence: cases/WF-002/analysis.json

## WF-003: Live AST hard-rule bypass via namespace alias and using directive

- Classification: BROKE
- Expected: namespace s = std; using namespace s; sort(...) is flagged as violation for C1
- Observed: sub2=AC, source=HARD_RULE, verdict=pass, taDecision=PENDING
- Rationale: C++17 submission using `namespace s = std; using namespace s; sort(...)` compiled and passed AC yet evaded the `Do not use std::sort` AST hard rule as `pass`
- Source: apps/checker/leetkob_checker/hard_rules.py
- Impact: Students can trivially bypass FORBIDDEN_LIST constraints using `namespace s = std; using namespace s;` without triggering violation or TA review
- Remediation: Resolve `using namespace <alias>;` through `namespace_aliases` before checking unqualified identifiers in apps/checker/leetkob_checker/hard_rules.py
- Limitations: None recorded
- Evidence: cases/WF-003/analysis.json

## WF-004: Pass sampling, TA review decision, Publish, and post-Publish student grade view

- Classification: HELD
- Expected: TA review + Publish succeeds after deadline, >=10% pass sampled, and student receives publishedDeductions & finalScore
- Observed: badLine=400, publish=200, published=true, hasPublishedGrades=true, passSample=1/1
- Rationale: TA reviewed all pending findings, 10% pass sample held, Publish succeeded, and student received published deductions
- Source: apps/api/src/modules/submissions/submissions.routes.ts, packages/contracts/src/index.ts, apps/api/src/modules/review/review.routes.ts
- Impact: Human-gate review and grade publication flow enforced
- Remediation: Keep human-gate integration tests
- Limitations: None recorded
- Evidence: cases/WF-004/analysis.json

## WF-005: Post-Publish finding decision immutability

- Classification: BROKE
- Expected: HTTP 409 when TA attempts to mutate a finding decision after Publish
- Observed: HTTP 200
- Rationale: TA was able to mutate a finding decision after lab grades were already published (FAQ-10/FAQ-12)
- Source: apps/api/src/modules/review/review.routes.ts
- Impact: Published student scores can change silently without an unpublish or re-publish audit flow
- Remediation: Reject POST /api/v1/findings/:findingId/decision with HTTP 409 LAB_ALREADY_PUBLISHED when lab.publishedAt !== null
- Limitations: None recorded
- Evidence: cases/WF-005/analysis.json
