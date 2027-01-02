# T174: cleaning red team and test data from the deployment

State: **done on 2027-01-02, 15:58 +07** ([result](#result-on-the-deployment)). The list below was read from the deployment on 2027-01-02 (+07) without
changing anything.

## What goes

| Kind | Name | Holds |
| --- | --- | --- |
| Lab | Sorting with merge sort (red team TV 07/12) | 6 submissions |
| Lab | D01 - Tong cac so - 20261207-155505 | 7 submissions, 1 TA decision |
| Lab | grading-walk-1512 sort-merge | 3 submissions |
| Lab | [test-ui3] PA3 walkthrough 2026-11-28 01:41 | 7 submissions |
| Lab | [test] run3 2026-11-28 19:29 | 3 submissions |
| Lab | [test] run3 attacks | 12 submissions |
| Class | [test] admin, [test] run3 | no lab |
| Account | `thu-ta@leetkob.test`, `thu-sv@leetkob.test` | no submission |

Hiep confirmed on 2027-01-02 that D01 is a lab of the red team. The database alone does not show it: its
7 submissions are by the shared test account `sv1`.

In total 6 labs, 38 submissions, 2 classes and 2 accounts. None of the labs is published and none
has an appeal.

## What stays

"PA5 marking" with its accounts and labs, including `grading-pa5-2812`; both `load-…` classes with
their 160 accounts; "Lớp thử nghiệm 1" and "2" with every other lab; all administrators.

## How

[t174-cleanup.sql](t174-cleanup.sql) names every row by id and title and runs in one transaction. It
stops when a listed row has another name, when a lab got a new submission or was published, and when
anything outside the list would be gone. TA decisions are append-only, so the script switches that
trigger off for the one decision above and on again in the same transaction. Costs in `model_calls`
stay, without their submission; `checker_model_attempts` of the 38 submissions go with them.

On the VM, in `~/leetkob`:

```sh
db() { docker compose -f deploy/docker-compose.yml exec -T postgres sh -c "$1"; }
umask 077
db 'pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB"' | gzip > ~/backup-before-t174-$(date -u +%F-%H%M).sql.gz
gzip -t ~/backup-before-t174-*.sql.gz
psql='psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1'
db "$psql -v apply=0" < docs/pa6/t174-cleanup.sql   # trial run, rolls back
db "$psql -v apply=1" < docs/pa6/t174-cleanup.sql   # removes
```

## Check of the script

Before the run, on 2027-01-02, on a throwaway `postgres:17-alpine` with migrations V1–V11 and made-up rows under the
same ids: the trial run changed nothing; an extra submission in a listed lab stopped the script; the
real run removed 6 labs, 38 submissions, 2 classes and 2 accounts and kept the other lab with its 4
submissions and decisions; afterwards deleting a TA decision was refused again; a second run stopped.

## Result on the deployment

2027-01-02, +07. Hiep approved the numbers of the trial run, Hoa confirmed that nobody was using the
deployment, and Hoang gave the order; the assistant ran the commands over SSH.

| Time | Step | Result |
| --- | --- | --- |
| 15:39, 15:53 | `apply=0` | The same rows both times, rolled back |
| 15:58:47 | New backup | `backup-before-t174-2027-01-02-085847.sql.gz`, 1,392,523 bytes, `gzip -t` passed, dump complete. On the VM and on Hoang's machine with the same SHA-256 (`557617fa…`), not in the repository |
| 15:58:47 | `apply=0` | The approved rows; any other number would have stopped the run |
| 15:58:48 | `apply=1` | Committed |

| Table | Before | After | Removed |
| --- | --- | --- | --- |
| `labs` | 33 | 27 | 6 |
| `submissions` | 488 | 450 | 38 |
| `findings` | 930 | 895 | 35 |
| `finding_reviews` | 29 | 28 | 1 |
| `classes` | 7 | 5 | 2 |
| `users` | 171 | 169 | 2 |
| `class_members` | 165 | 164 | 1 |
| `class_tas` | 9 | 6 | 3 |
| `deduction_appeals`, `grade_adjustments` | 12, 1 | 12, 1 | 0 |

Read from the database afterwards: no listed lab is left; "PA5 marking" still has 9 labs, 17
submissions, 2 students and its TA; the three G4 labs of T135 have their submission and findings; both
load classes have 80 students; the append-only trigger is on. The API logged no error.
