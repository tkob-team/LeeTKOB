# Verify-independent runs (T134 v4, pull request #82)

Three `eval/dev` runs and one `eval/own` run of the checker whose verification call does not
see the first call's reason, on 2026-12-01. They were made one after the other with
`scripts/marking-proxy-check.sh <set> <out> --env-file dev2.env -- --no-fallback` (the key of a
Google project other than the marker's; its value is not in this repository). These are local
runs, not CI.

Each folder has `calls.jsonl` (one line per pair, with the verification record of a verified
violation), `predictions.jsonl`, `summary.txt` of the script and `eval-report.txt`
(`node eval/dev/eval.mjs --data eval/<set> --predictions predictions.jsonl`).

| Folder | Wrongful | Recall | Unsure | Time |
| --- | --- | --- | --- | --- |
| `dev-1` | 0 | 35/37 | 2/102 | 360 s |
| `dev-2` | 0 | 36/37 | 2/102 | 366 s |
| `dev-3` | 0 | 35/37 | 2/102 | 361 s |
| `own` | 0 | 8/8 | 0/14 | 41 s |
