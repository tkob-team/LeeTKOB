"""The worker when a TA edits a constraint (docs/contract/constraint-edits.md)."""

import uuid

import psycopg
from test_worker import (  # noqa: F401 - the fixtures of the worker tests
    RecordingClient,
    database,
    db,
    findings,
    seed,
    violation_answer,
    worker,
)

Db = psycopg.Connection[tuple[object, ...]]


def edit(db: Db, submission: uuid.UUID, code: str, text: str) -> None:  # noqa: F811
    """What ConstraintRepository.change does to the tables that the worker reads."""
    with db.transaction():
        lab = db.execute("select lab_id from submissions where id = %s", (submission,)).fetchone()
        assert lab is not None
        db.execute("select 1 from labs where id = %s for update", lab)
        db.execute(
            "update lab_constraints set text = %s where lab_id = %s and code = %s",
            (text, lab[0], code),
        )
        db.execute(
            "delete from findings where submission_id = %s and constraint_code = %s",
            (submission, code),
        )
        db.execute(
            "update check_jobs set finished_at = null where submission_id = %s", (submission,)
        )


def job(db: Db, submission: uuid.UUID) -> tuple[object, ...]:  # noqa: F811
    row = db.execute(
        "select finished_at is not null, lease_token is not null from check_jobs"
        " where submission_id = %s",
        (submission,),
    ).fetchone()
    assert row is not None
    return row


def test_only_the_edited_constraint_is_checked_again(
    database: dict[str, object],  # noqa: F811
    db: Db,  # noqa: F811
) -> None:
    submission = seed(db)
    client = RecordingClient(violation_answer())
    checks = worker(database, client)
    assert checks.run_once() == "completed"
    before = findings(db, submission)
    asked = len(client.prompts)

    edit(db, submission, "C1", "Do not call `qsort`.")
    assert checks.run_once() == "completed"
    after = findings(db, submission)
    assert [(f[0], f[1], f[2]) for f in after][0] == ("C1", "pass", "hard_rule")
    assert after[1] == before[1]
    assert len(client.prompts) == asked  # C2 was not sent to the model again
    assert job(db, submission) == (True, False)


def test_an_edit_during_the_check_discards_the_old_answer_and_frees_the_job(
    database: dict[str, object],  # noqa: F811
    db: Db,  # noqa: F811
) -> None:
    submission = seed(db)
    checks = worker(database, RecordingClient(violation_answer()))
    claim = checks.claim()
    assert claim is not None
    graded = checks.grade(claim)
    edit(db, submission, "C1", "Do not call `qsort`.")

    assert checks.complete(claim, graded) is False
    assert findings(db, submission) == []
    assert job(db, submission) == (False, False)
    assert checks.run_once() == "completed"
    assert [(f[0], f[1]) for f in findings(db, submission)] == [("C1", "pass"), ("C2", "violation")]


def test_a_constraint_deleted_during_the_check_gets_no_finding(
    database: dict[str, object],  # noqa: F811
    db: Db,  # noqa: F811
) -> None:
    submission = seed(db)
    checks = worker(database, RecordingClient(violation_answer()))
    claim = checks.claim()
    assert claim is not None
    graded = checks.grade(claim)
    db.execute("delete from lab_constraints where code = 'C2'")

    assert checks.complete(claim, graded) is False
    assert checks.run_once() == "completed"
    assert [f[0] for f in findings(db, submission)] == ["C1"]


def test_a_lowered_deduction_during_the_check_keeps_the_answer(
    database: dict[str, object],  # noqa: F811
    db: Db,  # noqa: F811
) -> None:
    submission = seed(db)
    checks = worker(database, RecordingClient(violation_answer()))
    claim = checks.claim()
    assert claim is not None
    graded = checks.grade(claim)
    db.execute("update lab_constraints set deduction = 1 where code = 'C1'")
    assert checks.complete(claim, graded) is True
    assert len(findings(db, submission)) == 2
