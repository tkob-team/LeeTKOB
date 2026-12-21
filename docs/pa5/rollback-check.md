# Release and rollback check on the VM (T159)

Manual check of `deploy/release.sh` on the deployment
(README.md, "Deployment runbook", step 5). Run on the VM from the clone of step 2 of the runbook (`~/leetkob`), as the
user `ubuntu`. Times are in Asia/Ho_Chi_Minh (+07): write each one from `date '+%F %T %z'`.
Paste the output as printed; never paste `deploy/.env`.

Status: **not run yet**. Fill in every `<…>` below, then change this line to the date of the run.

| | |
| --- | --- |
| Operator | `<SV viết>` |
| Site | https://tkob-leetkob.duckdns.org |
| Commit expected after step 1 (`git rev-parse HEAD` on `main`) | `<sha>` |
| Release running before step 1 (`cat deploy/release.state`, or "none") | `<…>` |

## 0. Before

```sh
cd ~/leetkob
date '+%F %T %z'
git status --short && git log --oneline -1
cat deploy/release.state 2>/dev/null || echo "no release.state yet"
curl -s -o /dev/null -w '%{http_code}\n' https://tkob-leetkob.duckdns.org/api/version
```

Expected: a clean tree. Before the first `release.sh`, `/api/version` answers `401` (the
running images predate the endpoint) and there is no `release.state`.

- Time (+07): `<…>`
- Output:

```text
<…>
```

## 1. Deploy the new release

```sh
date '+%F %T %z'
git pull --ff-only && git rev-parse HEAD
RELEASE_URL=https://tkob-leetkob.duckdns.org sh deploy/release.sh
date '+%F %T %z'
cat deploy/release.state
curl -s https://tkob-leetkob.duckdns.org/api/version; echo
docker image ls --format '{{.Repository}}:{{.Tag}}' | grep '^leetkob-api'
```

Expected: `release: /api/version reports <sha>`, then `current=<sha>` and `previous=` the release
of step 0 (`pre-release` on the first run). `/api/version` shows the same SHA. In a browser, the
footer of `/login` shows `Phiên bản` and the first 7 characters of the SHA.

- Start (+07): `<…>`  End (+07): `<…>`
- Output:

```text
<…>
```

- Footer seen in the browser (7 characters): `<…>`

## 2. Roll back

```sh
date '+%F %T %z'
RELEASE_URL=https://tkob-leetkob.duckdns.org sh deploy/release.sh rollback
date '+%F %T %z'
cat deploy/release.state
curl -s -w '\n%{http_code}\n' https://tkob-leetkob.duckdns.org/api/version
docker compose -f deploy/docker-compose.yml ps --format '{{.Service}} {{.Image}}'
```

Expected: no build; `current=` is the previous release of step 1 and `previous=` the SHA of
step 1. If the previous release has a SHA, `/api/version` shows it. If it is `pre-release`,
`release.sh` prints `pre-release has no version to check`, `/api/version` answers `401` and the
footer is gone (those images predate the endpoint); the site itself still answers.

- Start (+07): `<…>`  End (+07): `<…>`
- Output:

```text
<…>
```

## 3. Deploy again

```sh
date '+%F %T %z'
RELEASE_URL=https://tkob-leetkob.duckdns.org sh deploy/release.sh
date '+%F %T %z'
cat deploy/release.state
curl -s https://tkob-leetkob.duckdns.org/api/version; echo
tail -n 3 deploy/release.log
```

Expected: the build is mostly cached; `/api/version` shows the SHA of step 1 again, `current=` is
that SHA and `previous=` the release of step 2. The log has the lines `release`, `rollback`,
`release`.

- Start (+07): `<…>`  End (+07): `<…>`
- Output:

```text
<…>
```

## 4. After

Log in once as each seeded role to confirm the site works on the redeployed release.

- Time (+07): `<…>`
- Result: `<…>`
