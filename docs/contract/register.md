# Contract: `POST /auth/register`

Status: 1.0.0 (T147). Source of truth for this endpoint: code and tests must follow this file. A
student creates their own account and is signed in with it. They then join a class with its invite
code ([classes](classes.md)): registering alone gives access to no lab.

## 1. Who may call it

Anyone; the endpoint is public. The role is always `STUDENT`. A TA account comes only from
[`POST /admin/users`](admin-users.md), and a request that names a role is refused.

## 2. Request

```
POST /auth/register
Content-Type: application/json

{ "email": "an@truong.edu.vn", "password": "…", "displayName": "Nguyễn An", "studentCode": "23120001" }
```

| Part | Rule |
| --- | --- |
| `Content-Type` | `application/json`, no charset or `charset=UTF-8`. Otherwise 415 `unsupported-media-type`. |
| Body | One JSON object of at most 4096 bytes in UTF-8 with exactly these four non-empty strings. Any other field, including `role`, is 400 `invalid-request`. |
| `email`, `displayName` | As in [`POST /admin/users`](admin-users.md), section 2. |
| `password` | As `newPassword` in [passwords](passwords.md), section 2. |
| `studentCode` | The student number (MSSV): 5 to 20 letters and digits, stored trimmed and in upper case. |

## 3. Order of checks and limits

1. `Content-Type` (415), then body and fields (400, naming the field). These do not count.
2. Limits per client address, taken as in [the login contract](post-auth-login.md), section 3: after
   20 refused registrations (409) within 15 minutes, or 5 for one email, and after 200 registrations
   within an hour, the answer is 429 `too-many-attempts` with `Retry-After`. The first limit is the
   one of failed sign-ins, because a 409 tells that an account exists; it is counted apart and never
   blocks signing in. The second leaves room for a class behind one campus address.
3. The email, in any letter case, has an account: 409 `email-already-exists`. The student number has
   one: 409 `student-code-already-exists`. Nothing changes. Of several requests at the same time, one
   gets 201.

## 4. 201 Created

`Cache-Control: no-store`, with the body of a sign-in: `token`, `role` (`STUDENT`), `displayName`,
`mustChangePassword` (false).

## 5. Limits of this version

- **The email and the student number are not verified.** Somebody can register with a number that is
  not theirs, and the owner then gets a 409 and has to ask the administrator. The administrator sees
  the number beside the email in `GET /admin/classes/{classId}/members`.
- The counts are in memory of the one API instance and start again with it.

## 6. Contract tests

`backend/src/test/java/com/leetkob/backend/auth/RegistrationContractTest.java` and
`RegistrationLimiterTest.java`.

## Changelog

| Version | Change |
| --- | --- |
| 1.0.0 | First version. |
