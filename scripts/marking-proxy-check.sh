#!/usr/bin/env bash
# Held-out run of the checker image the way a marker runs it (README, "Held-out run (marking)").
#
#   scripts/marking-proxy-check.sh DATA_DIR OUT_DIR [--allow HOST] [--expect-blocked]
#                                  [--env-file FILE] [-- ARGS]
#
# - An --internal Docker network has no route out. The checker container joins only that
#   network, so it can reach nothing but the proxy.
# - The proxy (squid) joins the internal network and the default bridge, and allows only
#   CONNECT to HOST:443 (default generativelanguage.googleapis.com). Everything else is denied.
# - The checker runs as the caller's uid:gid (--user), because the image user (uid 10001) cannot
#   write to OUT_DIR, which the caller owns.
# - The checker runs with --env-file marking.env (or $MARKING_ENV, or the file given with
#   --env-file, for example dev.env with a key of another project) and HTTPS_PROXY pointing to
#   the proxy, on DATA_DIR mounted read-only, and writes predictions.jsonl and calls.jsonl to
#   OUT_DIR. It is killed after 30 minutes, like a held-out run.
# - --allow other.example.com with --expect-blocked checks the negative case: every semantic
#   pair must be unsure and no model call may succeed.
#
# ARGS after -- go to leetkob-check (for example --no-fallback). The script never prints the
# environment file, the key or `docker inspect` output.
set -euo pipefail

usage() {
  echo "usage: $0 DATA_DIR OUT_DIR [--allow HOST] [--expect-blocked] [--env-file FILE] [-- CHECKER_ARGS]" >&2
  exit 2
}

[ $# -ge 2 ] || usage
data_dir=$(cd "$1" && pwd)
mkdir -p "$2"
out_dir=$(cd "$2" && pwd)
shift 2
allow_host=generativelanguage.googleapis.com
expect_blocked=0
env_choice=
checker_args=()
while [ $# -gt 0 ]; do
  case "$1" in
    --allow) [ $# -ge 2 ] || usage; allow_host=$2; shift 2 ;;
    --expect-blocked) expect_blocked=1; shift ;;
    --env-file) [ $# -ge 2 ] || usage; env_choice=$2; shift 2 ;;
    --) shift; checker_args=("$@"); break ;;
    *) usage ;;
  esac
done

repo=$(cd "$(dirname "$0")/.." && pwd)
env_file=${env_choice:-${MARKING_ENV:-$repo/marking.env}}
image=${CHECKER_IMAGE:-leetkob-checker}
proxy_image=${PROXY_IMAGE:-ubuntu/squid@sha256:6a097f68bae708cedbabd6188d68c7e2e7a38cedd05a176e1cc0ba29e3bbe029}
kill_after=${KILL_AFTER_SECONDS:-1800}
[ -f "$env_file" ] || { echo "missing $env_file (copy marking.env.example)" >&2; exit 2; }
[ -d "$data_dir/problems" ] || { echo "$data_dir has no problems/ folder" >&2; exit 2; }

run_id=leetkob-marking-$$
net=$run_id-net
proxy=$run_id-proxy
checker=$run_id-checker
conf_dir=$(mktemp -d)

cleanup() {
  docker rm -f "$checker" "$proxy" >/dev/null 2>&1 || true
  docker network rm "$net" >/dev/null 2>&1 || true
  rm -rf "$conf_dir"
}
trap cleanup EXIT

cat >"$conf_dir/squid.conf" <<EOF
http_port 3128
acl allowed_host dstdomain $allow_host
acl https_port port 443
acl CONNECT method CONNECT
http_access allow CONNECT allowed_host https_port
http_access deny all
cache deny all
access_log stdio:/var/log/squid/access.log
pid_filename none
EOF
chmod 0644 "$conf_dir/squid.conf"

echo ">> build $image"
docker build -q -t "$image" "$repo/checker" >/dev/null

echo ">> internal network $net, proxy allows CONNECT $allow_host:443 only"
docker network create --internal "$net" >/dev/null
docker run -d --name "$proxy" --network bridge \
  -v "$conf_dir/squid.conf:/etc/squid/squid.conf:ro" "$proxy_image" >/dev/null
docker network connect --alias proxy "$net" "$proxy"
# Read the log into a variable first: `docker logs | grep -q` under pipefail fails with SIGPIPE
# when grep exits before docker has finished writing, which reported a healthy proxy as dead.
proxy_up() {
  local logs
  logs=$(docker logs "$proxy" 2>&1) || true
  case "$logs" in *"Accepting HTTP"*) return 0 ;; *) return 1 ;; esac
}
for _ in $(seq 1 30); do
  if proxy_up; then break; fi
  sleep 1
done
proxy_up || {
  echo "proxy did not start" >&2
  docker logs "$proxy" >&2
  exit 1
}

echo ">> direct egress from the internal network must fail"
docker run --rm --network "$net" --entrypoint /app/.venv/bin/python "$image" -c '
import socket
for target in [("generativelanguage.googleapis.com", 443), ("8.8.8.8", 53), ("1.1.1.1", 443)]:
    try:
        socket.create_connection(target, timeout=5).close()
    except OSError as error:
        print("blocked", target[0], type(error).__name__)
    else:
        raise SystemExit(f"direct connection to {target[0]} succeeded")
'
echo ">> the proxy must refuse CONNECT to any other host"
docker run --rm --network "$net" -e ALLOW_HOST="$allow_host" \
  --entrypoint /app/.venv/bin/python "$image" -c '
import os, socket
for host in ["example.com", "api.openai.com", "generativelanguage.googleapis.com"]:
    if host == os.environ["ALLOW_HOST"]:
        continue
    with socket.create_connection(("proxy", 3128), timeout=10) as conn:
        conn.sendall(f"CONNECT {host}:443 HTTP/1.1\r\nHost: {host}:443\r\n\r\n".encode())
        status = conn.recv(200).split(b"\r\n", 1)[0].decode()
    print("proxy", host, "->", status)
    if " 200 " in status + " ":
        raise SystemExit(f"proxy allowed CONNECT to {host}")
'

echo ">> checker on $data_dir (killed after $kill_after s)"
rm -f "$out_dir/predictions.jsonl" "$out_dir/calls.jsonl"
started=$(date +%s)
docker run -d --name "$checker" --network "$net" \
  --memory 1g --pids-limit 256 --user "$(id -u):$(id -g)" \
  --env-file "$env_file" \
  -e HTTPS_PROXY=http://proxy:3128 -e https_proxy=http://proxy:3128 \
  -v "$data_dir:/data:ro" -v "$out_dir:/out" \
  "$image" --data /data --out /out/predictions.jsonl --call-log /out/calls.jsonl \
  "${checker_args[@]}" >/dev/null
(sleep "$kill_after" && docker kill "$checker") >/dev/null 2>&1 &
killer=$!
status=$(docker wait "$checker")
pkill -P "$killer" 2>/dev/null || true
kill "$killer" 2>/dev/null || true
elapsed=$(($(date +%s) - started))
docker logs "$checker" >"$out_dir/checker-stderr.log" 2>&1
docker exec "$proxy" cat /var/log/squid/access.log >"$out_dir/proxy-access.log" 2>/dev/null || true
echo "checker exit $status after $elapsed s"

docker run --rm --network none -v "$out_dir:/out:ro" -e ELAPSED="$elapsed" \
  -e EXIT_CODE="$status" -e ALLOW_HOST="$allow_host" -e EXPECT_BLOCKED="$expect_blocked" \
  --entrypoint /app/.venv/bin/python "$image" -c '
import json, os
if not os.path.exists("/out/calls.jsonl"):
    raise SystemExit("no call log: the checker was killed or failed (exit " + os.environ["EXIT_CODE"] + ")")
calls = [json.loads(x) for x in open("/out/calls.jsonl", encoding="utf-8")]
semantic = [c for c in calls if c["decided_by"] != "hard_rule"]
called = [c for c in calls if c["called"]]
answered = [c for c in called if c.get("outcome") == "ok"]
attempts = sum(int(c.get("attempts") or 0) for c in called)
cost = sum(float(c.get("cost_usd") or 0) for c in called)
cut = sum(1 for c in calls if c["decided_by"] == "deadline")
unsure = sum(1 for c in semantic if c["verdict"] == "unsure")
env = os.environ
lines = [
    "exit code          " + env["EXIT_CODE"],
    "elapsed seconds    " + env["ELAPSED"],
    "proxy allowlist    " + env["ALLOW_HOST"] + ":443",
    f"pairs              {len(calls)}",
    f"semantic pairs     {len(semantic)}",
    f"model calls        {len(called)} pairs, {attempts} attempts, {len(answered)} answered",
    f"cut by deadline    {cut}",
    f"semantic unsure    {unsure}",
    f"estimated cost USD {cost:.6f} (paid-tier prices; Free tier is billed 0)",
]
print("\n".join(lines))
if os.environ["EXPECT_BLOCKED"] == "1":
    assert answered == [], f"{len(answered)} calls succeeded through a blocked proxy"
    assert all(c["verdict"] == "unsure" for c in semantic), "a semantic pair is not unsure"
    print("blocked as expected: every semantic pair is unsure and no call succeeded")
' | tee "$out_dir/summary.txt"
[ "$status" = 0 ]
