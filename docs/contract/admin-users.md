# Contract: accounts created and reset by an administrator

Status: 1.1.0 (T148). Source of truth for `POST /admin/users` (sections 1 to 3) and
`POST /admin/users/{userId}/password-reset` (section 4). The server generates the password and
returns it once. It is temporary: the user must replace it before doing anything else
([passwords](passwords.md)).

## 1. Who may call it

| Caller | Result |
| --- | --- |
| No valid token, a user that no longer exists, or a token whose role differs from `users.role` | 401 `unauthenticated` |
| TA or STUDENT | 403 `class-access-denied`, like the other `/admin/` endpoints |
| ADMIN | 201 |

The caller is checked before the body.

## 2. Request

```
POST /admin/users
Authorization: Bearer <JWT>
Content-Type: application/json

{ "email": "ta03@truong.edu.vn", "displayName": "Nguyễn Văn An", "role": "TA" }
```

| Part | Rule |
| --- | --- |
| `Content-Type` | `application/json`, no charset or `charset=UTF-8`. Otherwise 415 `unsupported-media-type`. |
| Body | One JSON object of at most 4096 bytes in UTF-8 with exactly the fields below. Any other field, including `password`, is 400 `invalid-request`. |
| `email` | Required string. Trimmed and stored in lower case, at most 254 characters (as in [login](post-auth-login.md)). ASCII `local@domain` with at least two domain labels. |
| `displayName` | Required string, 1 to 100 characters after trimming, no control characters (tabs and line breaks included). |
| `role` | `TA` or `STUDENT`, exactly. `ADMIN` is 400: administrators are not created here. |

A 400 names the field in `errors[]` (`body` for the body itself or an unknown field).

## 3. Responses

### 201 Created

```
Content-Type: application/json
Cache-Control: no-store

{
  "id": "<UUID>",
  "email": "ta03@truong.edu.vn",
  "displayName": "Nguyễn Văn An",
  "role": "TA",
  "temporaryPassword": "<24 characters>"
}
```

`temporaryPassword` is 18 bytes from `SecureRandom` (144 bits) in base64url. Only its BCrypt hash is
stored, so no endpoint can return it again. It is never written to a log, an exception or a span. The
account can sign in with it at once.

### Errors (RFC 9457)

| `type` | Status | When |
| --- | --- | --- |
| `urn:leetkob:problem:invalid-request` | 400 | Section 2. |
| `urn:leetkob:problem:unauthenticated` | 401 | Section 1. |
| `urn:leetkob:problem:class-access-denied` | 403 | Section 1. |
| `urn:leetkob:problem:email-already-exists` | 409 | An account has this email in any letter case. That account is not changed. Of several requests at the same time for one email, one gets 201 and the others 409. |
| `urn:leetkob:problem:unsupported-media-type` | 415 | Section 2. |

## 4. `POST /admin/users/{userId}/password-reset`

For a user who lost their password, or an account whose first password was lost. No body. Callers as
in section 1, then `userId` is a UUID (400 `invalid-request`).

200 with the shape of the 201 above and a new `temporaryPassword`. The old password stops working and
every session of the user ends. An unknown id, and the id of an administrator, is 404
`urn:leetkob:problem:user-not-found`: administrators are not managed here.

## 5. Scope

- **A lost response loses the password.** The account then exists and a retry gets 409; reset it.
- Students can also [register](register.md) themselves. No CSV import (T149).
- The endpoint does not add the account to a class: a TA is assigned with `POST /classes/{classId}/tas`
  and a student joins with an invite code ([classes](classes.md)).

## 6. Contract tests

The reset and the temporary state are covered by `PasswordContractTest`.

`backend/src/test/java/com/leetkob/backend/auth/AdminUsersContractTest.java`:

| Test | Rule |
| --- | --- |
| `createsAnAccountThatSignsInWithTheTemporaryPassword` | 201 shape, `no-store`, normalized email and name, BCrypt hash, sign-in with the right role. |
| `newTaIsListedForAssignmentWithoutThePassword` | The TA appears in `GET /admin/tas`; the password is not readable. |
| `everyPasswordIsDifferent` | A new password for each account. |
| `existingEmailInAnyCaseConflictsAndTheAccountKeepsItsData` | 409, the old account unchanged. |
| `simultaneousRequestsForOneEmailCreateOneAccount` | One success, the others 409; the returned password is the stored one. |
| `invalidEmailIsRejected`, `emailAndDisplayNameLimits`, `onlyTaAndStudentCanBeCreated`, `unknownFieldsWrongTypesAndBrokenBodiesAreRejected` | Section 2. |
| `taAndStudentAreForbiddenWhateverTheBody`, `missingTokenUnknownUserOrChangedRoleIsUnauthenticated` | Section 1. |
| `thePasswordIsNeverLoggedEvenAtTraceLevel` | Section 3. |

## Changelog

| Version | Change |
| --- | --- |
| 1.0.0 | First version. |
| 1.1.0 | The password is temporary and must be replaced (T148); added the reset. |
