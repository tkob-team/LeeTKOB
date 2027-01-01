# The two T134 briefs, as given to Claude Code

The prompts that started [#81](https://github.com/tkob-team/LeeTKOB/pull/81) and [#82](https://github.com/tkob-team/LeeTKOB/pull/82), copied word for word (in Vietnamese). Nothing was
masked: they name key files (`marking.env`, `dev.env`, `dev2.env`) but hold no key value.

Source: the local prompt history of Claude Code on Hiep's machine, `~/.claude/history.jsonl`, read
on 2027-01-01 and copied by a script. The full session transcripts of 2026-12-01 are no longer
under `~/.claude/projects` (the oldest one there starts on 2026-12-03), so the assistant's replies
cannot be shown. The history file is local and not in this repository: nobody else can check the
copy against it.

## Brief for #81 (recall after the verification step)

Line 22 of the history file, session `9f9056f7`, 2026-12-01 09:33:49 UTC (16:33:49 +07). First
commit of the branch: [`c29d7a0`](https://github.com/tkob-team/LeeTKOB/commit/c29d7a0306c9f424d44413db8cb5e28195e686d0), 09:34:58 UTC.

````text
Lần chạy vừa rồi dùng marking.env: đó là key của người chấm, quota ngày đã hết (reset 15:00 giờ VN). Từ giờ chạy bằng dev.env ở gốc repo (cùng biến, key project khác, quota riêng). Không đọc, không in.
Nhánh mới feat/t134-verify-recall từ origin/main (sau khi #78 merge).
1. Thêm `dev.env` vào .git/info/exclude (KHÔNG sửa .gitignore). scripts/marking-proxy-check.sh: thêm tuỳ chọn chọn file env, mặc định vẫn marking.env. Commit riêng.
2. Kiểm pacing: lượt xác minh có đi qua _Pacer như lượt chính không (rate limit từng báo 16/15 RPM). Nếu không thì test trước (fake clock) rồi sửa, commit riêng. Các lần chạy luôn TUẦN TỰ.
3. Recall tụt (35/37, 34/37) vì bước xác minh bác violation thật. Đọc call log các cặp bị bác ở dev 1/2 (binary-search/s04 C2, dynamic-array/s04 C2, …): ghi lý do model bác. Sửa prompt xác minh cho TỔNG QUÁT, không nhắc lời giải dev: hỏi "code có vi phạm ràng buộc này theo nghĩa đen không, và các dòng evidence có thuộc chỗ vi phạm không" (ràng buộc về thuật toán hay cấu trúc thì vi phạm có thể nằm ở cả đoạn, không cần một dòng tự nó vi phạm); vẫn nói rõ ràng buộc khác được kiểm riêng. Thêm test fake cho hành vi mới nếu cần.
4. Chạy 3 lần dev + own TUẦN TỰ bằng dev.env, --no-fallback. Gặp 429 hết quota ngày thì DỪNG và báo.
Mục tiêu: 0 wrongful cả 3 lần (bắt buộc), recall ≥ 95% nếu được, unsure ≤ 20%. Nếu recall không lên mà wrongful xuất hiện lại, giữ prompt của #78 và báo.
AI-LOG T134 (bổ sung), push, gh pr create, CI, KHÔNG merge. Kết thúc bằng "Báo cáo cho phiên thảo luận:": lý do bị bác trước và sau khi sửa, bảng 3 lần dev + own, cặp đổi verdict, link PR, CI.
````

## Brief for #82 (independent verifier)

Line 23 of the history file, same session, 2026-12-01 10:53:40 UTC (17:53:40 +07). First commit of
the branch: [`56bd902`](https://github.com/tkob-team/LeeTKOB/commit/56bd902b1c64611ba0ab5c721aa4fb95a6dfd505), 10:54:54 UTC.

````text
NHIỆM VỤ: T134 v4, người xác minh độc lập. Nhánh feat/t134-verify-independent từ origin/main (đã có #79, #80, #81).
Chạy bằng --env-file dev2.env (đã có trong .git/info/exclude, không đọc). Luôn TUẦN TỰ, --no-fallback, gặp 429 hết quota ngày thì DỪNG.
1. Test trước: prompt xác minh KHÔNG chứa reason của lượt đầu (chỉ đề, một ràng buộc, code đánh số, các dòng evidence). Commit.
2. Code: bỏ reason lượt đầu khỏi prompt xác minh, giữ nguyên phần còn lại của prompt #78. Commit.
3. 3 lần eval/dev + 1 own.
LUẬT DỪNG: có 1 wrongful ở bất kỳ lần nào thì git revert cả hai commit, báo, không thử thêm vòng nào. Giữ chỉ khi cả 3 lần 0 wrongful VÀ recall trung bình cao hơn #78 (34,5/37).
AI-LOG bổ sung T134 v4 (By hand `<Hiệp viết>`), push, PR, CI, KHÔNG merge.
"Báo cáo cho phiên thảo luận:" ≤ 12 dòng: giữ hay revert, bảng 3 lần dev + own, cặp đổi verdict, link PR, CI.
````

## Not found

The brief that started [#78](https://github.com/tkob-team/LeeTKOB/pull/78) (line 17 of the history file, 05:44:25 UTC): the history keeps only
a reference to the pasted text, and that text is gone from `~/.claude/paste-cache`.
