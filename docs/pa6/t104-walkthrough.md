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

**Not covered:** a constraint that the model decides, and the deployment.
