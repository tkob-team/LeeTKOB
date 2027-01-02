# Contract: editing the constraints of a lab

Status: 1.0.0 (T104). Implements [FAQ-07](https://github.com/tkob-team/LeeTKOB-FAQ/blob/main/FAQ.md#faq-07).
Source of truth for these endpoints: code and tests must follow this file.

| Method and path | Purpose |
| --- | --- |
| `POST /labs/{labId}/constraints` | Adds one constraint. Body as an item of `constraints` in [lab authoring](lab-authoring.md): `{code, text, deduction}`. 201. |
| `PUT /labs/{labId}/constraints/{constraintCode}` | Replaces `{text, deduction}`, both required. The code never changes. 200. |
| `DELETE /labs/{labId}/constraints/{constraintCode}` | Removes the constraint. 204. |
| `GET /labs/{labId}/constraint-edits` | The history, oldest first. 200. |

Every response has `Cache-Control: no-store`.

## 1. What is allowed when

| Time (server clock) | Add | Change the text | Lower the deduction | Raise the deduction | Delete |
| --- | --- | --- | --- | --- | --- |
| Before `opensAt` | yes | yes | yes | yes | yes |
| From `opensAt` until Publish | 409 | yes | yes | 409 | yes |
| After Publish | 409 `lab-already-published` for everything | | | | |

The 409 in the second row is `constraint-edit-not-allowed`. "Lower" and "raise" compare with the
current value, so a deduction that was lowered cannot go back up. After `opensAt` the text may only
be made clearer without changing its meaning. The server cannot check that: the page says it, and the
history lets a student compare.

## 2. Access and order of checks

1. Token, user and unchanged role (401); role TA (403 `forbidden-role`).
2. `labId` is a UUID (400 `invalid-request`).
3. The TA teaches the class, else 404 `lab-not-found`, the same as for an unknown lab.
4. Not published (409), then the rule of section 1 for adding (409).
5. The constraint exists (404 `constraint-not-found`).
6. `Content-Type` (415) and body (400, naming the field). A duplicate code and a 21st constraint are
   400 on `code`.
7. The rule of section 1 for raising (409).

The history may also be read by a student of the class (404 otherwise, 409 `lab-not-open` before the
opening); `ADMIN` is 403.

## 3. What an edit does

In one transaction that holds the lock of the lab, which Publish, reviews and sampling take too:

- The change is stored, with one row in `constraint_edits`: old and new text and deduction, who, when.
  The table is append-only.
- Every finding of this constraint and every TA decision on it moves to `cancelled_findings` and
  `cancelled_finding_reviews`. Decisions stay append-only: the database lets one leave
  `finding_reviews` only when the same row is in the second table. Other constraints keep theirs.
- After a change, the finished check jobs of the lab are opened again. The checker grades only the
  constraints without a finding, so the others cost no model call. A deleted constraint needs no check.
- The random 10% sample has to be prepared again, and Publish waits for it
  ([human gate](human-gate.md)).

A `PUT` with the current values changes nothing and is not recorded. Lowering only the deduction
cancels and checks again too, as FAQ-07 says "each edit".

**A check that is running during an edit** was made with the old text. Before it stores anything, the
checker takes the lock of the lab and compares the constraints it graded with the current ones. When
they differ it stores nothing and frees the job, which is then graded with the new text.

**Cost:** each edit of a constraint that the model decides costs up to two model calls per accepted
submission, and they count towards the cost cap of the lab. Past the cap the result is `unsure`.

## 4. History items

`id`, `code`, `action` (`add`, `change`, `delete`), `oldText`, `oldDeduction` (null for `add`),
`newText`, `newDeduction` (null for `delete`), `editedAt` (RFC 3339 UTC). The TA view adds
`editorName` (null when the account has none). A student gets only the edits since `opensAt`, and
`GET /labs/{labId}` shows the time of the latest of them as `constraintsEditedAt`.

Cancelled findings and decisions are kept for the audit in the database; no endpoint returns them.

## 5. Contract tests

`backend/src/test/java/com/leetkob/backend/lab/ConstraintEditContractTest.java`, the rows of
`AccessMatrixContractTest`, and for the checker `checker/tests/test_constraint_edits.py`.

## Changelog

| Version | Change |
| --- | --- |
| 1.0.0 | First version. |
