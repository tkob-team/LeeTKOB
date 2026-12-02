#!/usr/bin/env bash
# Usage: bash docs/pa4/deploy-check/check-publish.sh   (BASE, LAB and AFTER_PUBLISH can be set in the environment)
# Checks the rules of POST /labs/{labId}/publish and POST /labs/{labId}/review-sample on a running
# deployment, with direct requests (docs/contract/human-gate.md). It asks for the token of ta1 and
# the passwords of sv1 and ta2 with `read -s` (nothing is echoed, stored or put in a command line),
# and prints the status and body of each call with the UTC time. Needs curl and python3.
#   1. ta1 publishes before sampling                       -> 409 review-incomplete
#   2. sv1 publishes                                       -> 403 forbidden-role
#   3. ta2 (TA of another class) publishes                 -> 404 lab-not-found
#   4. ta1 samples twice                                   -> 200 both times, same sampledPasses
#   5. ta1 publishes with undecided findings               -> 409 review-incomplete + pendingReviews
#   6. only with AFTER_PUBLISH=1, after every finding was decided and the lab published in the UI:
#      ta1 publishes again                                 -> 200, the same publishedAt
set -u

BASE=${BASE:-https://tkob-leetkob.duckdns.org/api}
LAB=${LAB:-1133ae71-ebda-44e5-8561-6cec4d75fe6f}

read -rsp "Token ta1: " TA1_TOKEN; echo
read -rsp "Mật khẩu sv1@leetkob.test: " SV1_PASSWORD; echo
read -rsp "Mật khẩu ta2@leetkob.test: " TA2_PASSWORD; echo

stamp() { date -u +%H:%M:%S; }

# Token of a seed account; the password goes to curl on stdin, never in an argument.
login() { # email password
  EMAIL=$1 PASSWORD=$2 python3 -c 'import json,os,sys; sys.stdout.write(json.dumps({"email": os.environ["EMAIL"], "password": os.environ["PASSWORD"]}))' |
    curl -s -X POST -H 'Content-Type: application/json' --data-binary @- "$BASE/auth/login" |
    python3 -c 'import json,sys; print(json.load(sys.stdin).get("token", ""))'
}

call() { # title, token, method, path
  echo "== $1  ($(stamp))"
  local out
  out=$(curl -s -w '\n%{http_code}' -X "$3" -H "Authorization: Bearer $2" "$BASE$4")
  echo "HTTP ${out##*$'\n'}"
  echo "${out%$'\n'*}"
  echo
  LAST_BODY=${out%$'\n'*}
}

SV1_TOKEN=$(login sv1@leetkob.test "$SV1_PASSWORD")
TA2_TOKEN=$(login ta2@leetkob.test "$TA2_PASSWORD")
unset SV1_PASSWORD TA2_PASSWORD

call "1) ta1 publish before sampling / with undecided items (expect 409)" "$TA1_TOKEN" POST "/labs/$LAB/publish"
call "2) sv1 publish (expect 403)" "$SV1_TOKEN" POST "/labs/$LAB/publish"
call "3) ta2, a TA of another class, publish (expect 404)" "$TA2_TOKEN" POST "/labs/$LAB/publish"

call "4a) ta1 review-sample, first time" "$TA1_TOKEN" POST "/labs/$LAB/review-sample"
first=$LAST_BODY
call "4b) ta1 review-sample, second time (expect the same sample)" "$TA1_TOKEN" POST "/labs/$LAB/review-sample"
if [ "$first" = "$LAST_BODY" ]; then echo "=> the two samples are the SAME"; else echo "=> the two samples DIFFER"; fi
echo

call "5) ta1 publish after sampling, items still undecided (expect 409 with pendingReviews)" "$TA1_TOKEN" POST "/labs/$LAB/publish"

if [ "${AFTER_PUBLISH:-0}" = 1 ]; then
  call "6) ta1 publish again after publication (expect 200, same publishedAt)" "$TA1_TOKEN" POST "/labs/$LAB/publish"
fi
