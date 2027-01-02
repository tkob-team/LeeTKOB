# T174: cleaning red team and test data from the deployment

State: **not run yet**. The list below was read from the deployment on 2027-01-02 (+07) without
changing anything.

## What goes

| Kind | Name | Holds |
| --- | --- | --- |
| Lab | Sorting with merge sort (red team TV 07/12) | 6 submissions |
| Lab | grading-walk-1512 sort-merge | 3 submissions |
| Lab | [test-ui3] PA3 walkthrough 2026-11-28 01:41 | 7 submissions |
| Lab | [test] run3 2026-11-28 19:29 | 3 submissions |
| Lab | [test] run3 attacks | 12 submissions |
| Class | [test] admin, [test] run3 | no lab |
| Account | `thu-ta@leetkob.test`, `thu-sv@leetkob.test` | no submission |

In total 5 labs, 31 submissions, 2 classes and 2 accounts. None of the labs is published, and none
has a TA decision or an appeal.

## What stays

"PA5 marking" with its accounts and labs, including `grading-pa5-2812`; both `load-…` classes with
their 160 accounts; "Lớp thử nghiệm 1" and "2" with every other lab; all administrators.

"D01 - Tong cac so - 20261207-155505" stays as well. Its class is taught by `ta1` and all 7 submissions
are by `sv1` (2026-12-07, 16:05–17:47 +07). Both are the shared test accounts, which the red team and
we used, and nothing in the database tells who was signed in. Hiep's rule: when not certain, keep it.

## How

[t174-cleanup.sql](t174-cleanup.sql) names every row by id and title and runs in one transaction. It
stops when a listed row has another name, when a lab got a new submission or was published, and when
anything outside the list would be gone. No trigger is switched off. Costs in `model_calls`
stay, without their submission; `checker_model_attempts` of the 31 submissions go with them.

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

On 2027-01-02, on a throwaway `postgres:17-alpine` with migrations V1–V11 and made-up rows under the
same ids: the trial run changed nothing; an extra submission in a listed lab stopped the script, and
so did a TA decision in one; the real run removed 5 labs, 31 submissions, 2 classes and 2 accounts
and kept the other labs with their submissions and decisions; a second run stopped.

## Result on the deployment

To be added after the run: time, backup file, output of both runs.
