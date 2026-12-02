#!/usr/bin/env bash
# Chạy trên máy có curl; nhập token ta1, mật khẩu sv1, ta2 khi được hỏi; đã chạy 2026-12-02 03:08 UTC trên fa4352c.
BASE=https://tkob-leetkob.duckdns.org/api
LAB=1133ae71-ebda-44e5-8561-6cec4d75fe6f
read -rs -p "Token ta1: " TA1; echo
login() {  # $1 = email; hỏi mật khẩu, in ra token
  read -rs -p "Mật khẩu $1: " P; echo >&2
  curl -s -X POST "$BASE/auth/login" -H 'Content-Type: application/json' \
    -d "{\"email\":\"$1\",\"password\":\"$P\"}" | sed -n 's/.*"token":"\([^"]*\)".*/\1/p'
  unset P
}
SV1=$(login sv1@leetkob.test)
TA2=$(login ta2@leetkob.test)
call() { echo "== $1  ($(date '+%H:%M:%S'))"
  curl -s -o /tmp/body.json -w "HTTP %{http_code}\n" -X POST "$BASE$3" -H "Authorization: Bearer $2"
  head -c 400 /tmp/body.json; echo; echo; }
call "1) ta1 publish khi chưa lấy mẫu (kỳ vọng 409)" "$TA1" "/labs/$LAB/publish"
call "2) sv1 publish (kỳ vọng 403)" "$SV1" "/labs/$LAB/publish"
call "3) ta2 lớp khác publish (kỳ vọng 404)" "$TA2" "/labs/$LAB/publish"
call "4a) ta1 review-sample lần 1" "$TA1" "/labs/$LAB/review-sample"
cp /tmp/body.json /tmp/sample1.json
call "4b) ta1 review-sample lần 2" "$TA1" "/labs/$LAB/review-sample"
cmp -s /tmp/sample1.json /tmp/body.json && echo "=> Hai lần lấy mẫu GIỐNG NHAU" || echo "=> KHÁC NHAU"
call "5) ta1 publish sau khi lấy mẫu, còn mục chưa duyệt (kỳ vọng 409, có pendingReviews)" "$TA1" "/labs/$LAB/publish"
unset TA1 SV1 TA2
