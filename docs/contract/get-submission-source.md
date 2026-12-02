# Contract: `GET /labs/{labId}/submissions/{submissionId}/source`

Status: 1.0.0 (T136). Source of truth for this endpoint: code and tests must follow this file. It lets a TA read the whole source of a submission while reviewing findings. The [review queue](get-review-queue.md) still never carries source code; this is the only endpoint that does, and only for the lab's TAs.

## 1. Who may call it

| Caller | Result |
| --- | --- |
| No token, or an invalid token | 401, as for every endpoint |
| A user whose role in the token no longer matches `users.role` | 401 `unauthenticated` |
| `STUDENT` or `ADMIN` | 403 `forbidden-role`, also for the student's own submission (a student reads their code from their own copy; this endpoint is the reviewer's) |
| `TA` of a class other than the lab's class, or an unknown lab | 404 `lab-not-found` (the same answer, so a lab id cannot be probed) |
| `TA` of the lab's class, and a submission that does not exist or belongs to another lab | 404 `submission-not-found` |
| `TA` of the lab's class and a submission of that lab | 200 |

Any submission of the lab can be read, counted or not, before or after the deadline and the publication. `labId` and `submissionId` must be UUIDs; otherwise 400 `invalid-request`.

## 2. Response

```
HTTP/1.1 200 OK
Content-Type: application/json
Cache-Control: no-store

{ "language": "cpp", "source": "#include <cstdio>\nint main() { return 0; }\n", "lineCount": 2 }
```

| Field | Type | Rule |
| --- | --- | --- |
| `language` | string | Always `cpp` (C++17), the only language of the lab. |
| `source` | string | The submitted code exactly as stored: same characters, same line breaks. |
| `lineCount` | integer | The number of lines the code has when shown line by line: the number of line feeds, plus one when the text does not end with a line feed. It matches the 1-based `line` numbers of the findings' `evidence`. An empty text has 0. |

## 3. Errors (RFC 9457)

`application/problem+json` with `type`, `title`, `status`, `detail` and `instance`, as in [the intake contract](post-labs-submissions.md). Types: `urn:leetkob:problem:forbidden-role` (403), `lab-not-found` (404), `submission-not-found` (404), `invalid-request` (400).

## 4. Scope

- Read only. It changes no data, adds no migration and does not touch the review or publish endpoints.
- No download, no diff, no highlighting of evidence on the server: the page marks the evidence lines itself.
- Source code of students is private. The response is `no-store`, and no log line carries the code.

## 5. Changing this contract

The rules of [the intake contract](post-labs-submissions.md#7-changing-this-contract) apply.

### Changelog

| Version | Change |
| --- | --- |
| 1.0.0 | First version (T136). |

## 6. Contract tests this file requires

`backend/src/test/java/com/leetkob/backend/review/SubmissionSourceContractTest.java`:

| Test | Rule |
| --- | --- |
| `taOfTheLabSeesTheWholeSource` | Section 2: `language`, exact `source`, `lineCount`, `no-store`; also an uncounted and a late submission. |
| `lineCountFollowsTheLineBreaks` | Section 2: with and without a final line feed, one line, empty. |
| `studentAndAdminAreForbidden` | Section 1: 403 `forbidden-role`, also for the student's own submission. |
| `taOfAnotherClassGetsLabNotFound` | Section 1: 404 `lab-not-found`. |
| `submissionOfAnotherLabOrUnknownGetsSubmissionNotFound` | Section 1: 404 `submission-not-found`. |
| `malformedIdsAreInvalidRequests` | Section 1: 400 `invalid-request`. |
| `noTokenIsUnauthorized` | Section 1: 401. |
