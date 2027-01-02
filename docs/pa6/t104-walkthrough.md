# T104: edit, check again, review, Publish

Run on 2027-01-02, 14:30 +07, on one machine, not on the deployment: the API, the UI and the checker
worker of this branch on a new PostgreSQL 17 (migrations up to V15). A script in headless Chrome
clicked through the real pages; nobody did it by hand. The worker ran with `MODEL_OFF=1`, and both
constraints are ban lists, so no model was called. The lab, two accepted submissions and their check
jobs were inserted with SQL; the judge did not run.

Lab past its deadline: C1 "Do not use `algorithm` or `std::sort`." (3 points), C2 "Do not use `goto`."
(4 points). `sv1` calls `std::sort`, `sv2` does not.

| Step | Result |
| --- | --- |
| TA opens the review queue | The sample is drawn; C1 of `sv1` is `violation`, one `pass` is sampled |
| TA accepts both | No pending item |
| TA changes C1 to "Do not use `std::sort`." and 2 points | Saved; "Công bố điểm" is locked again |
| The worker checks C1 of both submissions again | 2 old findings and 2 decisions moved to the cancelled tables; C2 kept; no open job |
| TA opens the queue | C1 of `sv1` is `violation` again and a new sample is drawn ([screenshot](t104/rechecked.png)) |
| TA accepts both and publishes | Published |
| TA tries to edit C1 | Refused: "Lab đã được công bố" |
| Students open the lab | `sv1` 8/10, `sv2` 10/10, both see when the constraint was edited ([screenshot](t104/student.png)) |

No error in the logs of the API and the worker.

## Only the deduction is lowered

2027-01-02, 16:49 +07, the same way, on this branch merged with T148, T165, T177 and T188.

| Step | Result |
| --- | --- |
| TA reviews both pending items | "Công bố điểm" can be pressed |
| TA raises C1 from 3 to 5 | Refused: "Lab đã mở: chỉ được giảm, tối đa 3." |
| TA lowers C1 to 2, same text | Saved; "Công bố điểm" is locked again |
| The worker checks again | 2 items to review again: the old decisions are gone |
| TA reviews them and publishes | Published; `sv1` sees 8/10 and the date of the edit |

## Again on the merged version

2027-01-02, 17:38–17:39 +07, on `2022694`: this branch after the merge of `main` with T148, T165, T177,
T188 and T196. Both scripts above ran again on a new database (migrations V13 and V15, no V14), and
every step gave the result in the tables. One difference: the TA had one item to review again, not
two, because the random sample fell on C2, which the edit does not touch. No error in the logs.

**Not covered:** a constraint that the model decides, and the deployment.
