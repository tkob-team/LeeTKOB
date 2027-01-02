# Contract: temporary passwords and changing a password

Status: 1.0.0 (T148). Source of truth for `POST /auth/password` and for what an account with a
temporary password may do. An administrator hands out temporary passwords with
[`POST /admin/users` and the reset](admin-users.md).

## 1. State of the account

Checked on every request with a valid token, before the endpoint (`AccountStateFilter`), except on
the public `POST /auth/login` and `GET /version`:

| State of the user | Result |
| --- | --- |
| The password was changed or reset after the token was issued (`iat` < `users.tokens_valid_after`) | 401 `unauthenticated` |
| The password is temporary (`users.must_change_password`) | 403 `password-change-required` on every path except `POST /auth/password` |
| Otherwise | The endpoint decides |

Accounts from before T148, and those of the seed scripts, have neither: nothing changes for them.

`iat` has whole seconds. After a change, a token issued earlier in the same second stays valid. After
a reset it does not, and in turn a sign-in within that second has to be repeated. An event stream
that is already open runs to its own end.

## 2. `POST /auth/password`

Any signed-in user changes their own password; no id is accepted.

```
POST /auth/password
Authorization: Bearer <JWT>
Content-Type: application/json

{ "currentPassword": "…", "newPassword": "…" }
```

Order of checks: token, user and role (401); `Content-Type` (415); body and `newPassword` rules
(400); attempt limit (429); current password (400); new equal to current (400).

| Field | Rule |
| --- | --- |
| Body | One JSON object of at most 4096 bytes in UTF-8 with exactly these two fields, both non-empty strings. |
| `newPassword` | At least 8 characters, not only white space, at most 72 bytes in UTF-8 (BCrypt), no control character, different from the current one. Stored as sent, never trimmed. |
| `currentPassword` | A wrong one is 400 `invalid-request` naming the field. It is not a 401, because the session is fine and clients sign out on a 401. |

Wrong current passwords are limited like sign-ins ([login](post-auth-login.md), section 3): 5 per
user and address in 15 minutes, then 429 `too-many-attempts` with `Retry-After`. They are counted
apart from sign-ins of the email, so somebody with a stolen session cannot lock the person out.

200, `Cache-Control: no-store`, with the body of a sign-in: `token` (new), `role`, `displayName`,
`mustChangePassword` (false). Every older token of this user ends.

## 3. Contract tests

`backend/src/test/java/com/leetkob/backend/auth/PasswordContractTest.java` covers the whole file.

## Changelog

| Version | Change |
| --- | --- |
| 1.0.0 | First version. |
