# T107 implementation brief

Recorded before implementation on 2026-12-21 (Asia/Ho_Chi_Minh).

Implement the next Hoang-owned tracker task after T106: a class TA can correct
the score of an individual published counted submission with a required reason;
the student sees the new score in the lab list and submission result.

Add a new append-only grade adjustment event table with reviewer, server time,
reason, previous score and new score. Serialize with the existing lab lock.
Never change findings, appeal resolutions, original reviews or publication.
Validate a score of 0 through 10 with at most two decimal places and a nonblank
bounded reason. Enforce persisted TA role, current class assignment, publication
and counted-submission ownership before recording a correction.

The latest explicit adjustment overrides the calculated grade. Later appeal
decisions still change the effective deduction list but preserve the explicit
score; the TA can record another correction with a reason. Show this rule in
the UI and contract rather than silently changing a manual correction.

Add a TA page listing published counted submissions and correction forms;
expose the latest adjustment reason/time to its student. Add new contract and
UI tests with code, preserve existing tests/dependencies, run all four root
gates and create a separate PR stacked on T106. No deployment or release tag.
