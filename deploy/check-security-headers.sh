#!/bin/sh
# Proves that the nginx of the web service sends the security headers on every kind of answer:
# the page, a client-side route, an asset, a 404 and a proxied /api/ request that fails. Runs the
# real deploy/nginx.conf and deploy/security-headers.conf in the nginx image of
# docker-compose.yml with a stub page. Needs Docker; pulls nginx on the first run.
#
#   sh deploy/check-security-headers.sh
set -eu

cd "$(dirname "$0")"
name="leetkob-headercheck-$$"
html=$(mktemp -d)
cleanup() {
  docker rm -f "$name" >/dev/null 2>&1 || true
  rm -r "$html"
}
trap cleanup EXIT

chmod 755 "$html" # mktemp makes it private; the nginx worker is another user
mkdir "$html/assets"
printf '<!doctype html><title>stub</title>\n' >"$html/index.html"
printf 'console.log(1)\n' >"$html/assets/app.js"
# nginx resolves the /api/ upstream at start-up, so "api" must exist (nothing listens there).
docker run -d --quiet --name "$name" --add-host api:127.0.0.1 \
  -v "$PWD/nginx.conf:/etc/nginx/conf.d/default.conf:ro" \
  -v "$PWD/security-headers.conf:/etc/nginx/security-headers.conf:ro" \
  -v "$html:/usr/share/nginx/html:ro" nginx:1.29-alpine >/dev/null

headers_of() { # path -> response header lines, lower-cased names, as nginx sent them
  # A raw HTTP/1.0 request, because wget does not print the headers of a 404 or 502 answer; the
  # sleep keeps nc open until a proxied answer arrives.
  docker exec "$name" sh -c \
    "(printf 'GET $1 HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n'; sleep 1) | nc -w 3 127.0.0.1 80" |
    tr -d '\r' | awk '
      NF == 0 { exit }
      /^[A-Za-z-]+:/ { name = tolower($1); sub(/^[^:]*: */, ""); print substr(name, 1, length(name) - 1) ": " $0 }'
}

for _ in 1 2 3 4 5 6 7 8 9 10; do
  headers_of /login | grep -q '^content-type:' && break
  sleep 1
done

status=0
fail() {
  echo "FAIL: $1" >&2
  status=1
}

check_path() { # path
  seen=$(headers_of "$1")
  echo "== $1"
  for want in "strict-transport-security: max-age=31536000" \
    "x-content-type-options: nosniff" \
    "referrer-policy: strict-origin-when-cross-origin"; do
    count=$(printf '%s\n' "$seen" | grep -c -i -x -F "$want" || true)
    [ "$count" = 1 ] || fail "$1 sends '$want' $count times, expected once"
  done
  csp=$(printf '%s\n' "$seen" | grep '^content-security-policy: ' || true)
  [ -n "$csp" ] || fail "$1 sends no Content-Security-Policy"
  [ "$(printf '%s\n' "$seen" | grep -c '^content-security-policy: ')" = 1 ] ||
    fail "$1 sends more than one Content-Security-Policy"
  for part in "default-src 'self'" "script-src 'self' 'sha256-" "frame-ancestors 'none'" \
    "object-src 'none'" "base-uri 'self'" "form-action 'self'" "connect-src 'self'" \
    "style-src 'self' https://fonts.googleapis.com;" "font-src https://fonts.gstatic.com;"; do
    printf '%s\n' "$csp" | grep -q -F "$part" || fail "$1: the policy lacks: $part"
  done
  printf '%s\n' "$csp" | grep -q -E "unsafe-eval|script-src[^;]*unsafe-inline" &&
    fail "$1: the policy allows unsafe script"
  return 0
}

check_path /login          # client-side route: index.html
check_path /               # the page
check_path /assets/app.js  # asset with its own Cache-Control
check_path /.env           # 404
check_path /api/auth/login # proxied; the API is not there, so nginx answers 502

if [ "$status" -eq 0 ]; then
  echo "PASS: every answer carries CSP, HSTS, nosniff and Referrer-Policy exactly once"
fi
exit "$status"
