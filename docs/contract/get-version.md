# Running version

Status: 1.0.0 (T159).

## GET /version

Public: no login needed (behind nginx the path is `/api/version`). Returns the commit and the build
time of the running backend image with `Cache-Control: no-store`. Any other method on `/version`
needs a valid JWT like every other path.

| Field | Meaning |
| --- | --- |
| `commit` | Full Git commit SHA the image was built from (build argument `GIT_SHA`); `unknown` when the image was built without it. |
| `builtAt` | Build time in ISO 8601 UTC (`2026-12-21T03:04:05Z`, build argument `BUILT_AT`); `unknown` when not given. |

```json
{"commit": "0123456789abcdef0123456789abcdef01234567", "builtAt": "2026-12-21T03:04:05Z"}
```

`deploy/release.sh` passes both arguments and checks after `up -d` that `commit` equals the
commit it built. The frontend footer shows the first 7 characters of `commit`.

Tests: `backend/src/test/java/com/leetkob/backend/version/VersionContractTest.java`.
