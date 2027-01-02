# T132: IDOR and BFLA matrix

`backend/src/test/java/com/leetkob/backend/security/AccessMatrixContractTest.java` calls every
endpoint of the API as somebody who must be refused. The expected answers were written from
`docs/contract/`, not from the code. Run on 2027-01-02 (+07), on PostgreSQL 17 in Testcontainers:

```sh
cd backend && sh ./mvnw -B -ntp test -Dtest=AccessMatrixContractTest
```

| Caller or id | Expected |
| --- | --- |
| No token | 401 `unauthenticated` |
| Wrong role | 403 `forbidden-role`, or `class-access-denied` on `/classes` and `/admin/` |
| TA or student of another class | 404, the same answer as for an unknown id |
| Another student of the same class, on a submission | 404 `submission-not-found` |
| An id that does not exist, or exists in another class or lab | 404 |
| An id that is not a UUID | 400 `invalid-request` |

After each refusal, every table must hold the same rows as before. Each endpoint is also called by
its owner with the same body, so that a refusal cannot come from a wrong request. The test lists the
endpoints from Spring: a new endpoint without a row in the matrix fails.

**Result:** 242 tests, all green. No access error was found and no product code changed.

**Does it find a missing check?** Yes, tried once and undone: without the owner condition in
`SubmissionRepository.status` and the role check in `ClassroomService.removeTa`, 6 tests failed.

**Not covered:** `POST /auth/login` and `GET /version` need no token. A `userId` that is not in the
class is a success on the two `DELETE /admin/classes/…` endpoints (`classes.md` 1.3.0). The matrix
checks the API in a test, not the deployment.
