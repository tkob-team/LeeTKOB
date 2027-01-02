package com.leetkob.backend.lab;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Edits of lab constraints with their history (docs/contract/constraint-edits.md). */
@Repository
class ConstraintRepository {

  /** The lab as the edit rules need it. */
  record Lab(Instant opensAt, Instant publishedAt) {}

  /** One edit; the old values are null for an added constraint, the new ones for a deleted one. */
  record Edit(
      UUID id,
      String code,
      String action,
      String oldText,
      BigDecimal oldDeduction,
      String newText,
      BigDecimal newDeduction,
      String editorName,
      Instant editedAt) {}

  private final JdbcClient jdbc;

  ConstraintRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Locks the lab row of a TA of its class. Publish, reviews, sampling and the checker's last step
   * take the same lock, so none of them runs in the middle of an edit.
   */
  Optional<Lab> lock(UUID lab, UUID ta) {
    return jdbc.sql(
            """
            select l.opens_at, l.published_at from labs l
            join class_tas t on t.class_id = l.class_id
            where l.id = ? and t.user_id = ?
            for update of l
            """)
        .params(lab, ta)
        .query((row, n) ->
            new Lab(
                row.getTimestamp("opens_at").toInstant(),
                row.getTimestamp("published_at") == null
                    ? null
                    : row.getTimestamp("published_at").toInstant()))
        .optional();
  }

  Optional<LabRequestParser.Constraint> find(UUID lab, String code) {
    return jdbc.sql(
            "select code, text, deduction from lab_constraints where lab_id = ? and code = ?")
        .params(lab, code)
        .query(LabRequestParser.Constraint.class)
        .optional();
  }

  int count(UUID lab) {
    return jdbc.sql("select count(*) from lab_constraints where lab_id = ?")
        .param(lab)
        .query(Integer.class)
        .single();
  }

  void add(UUID lab, LabRequestParser.Constraint added, UUID ta) {
    jdbc.sql(
            """
            insert into lab_constraints (lab_id, code, ordinal, text, deduction)
            select ?, ?, coalesce(max(ordinal), 0) + 1, ?, ? from lab_constraints where lab_id = ?
            """)
        .params(lab, added.code(), added.text(), added.deduction(), lab)
        .update();
    record(lab, added.code(), "add", null, added, ta);
  }

  void change(
      UUID lab, LabRequestParser.Constraint old, LabRequestParser.Constraint changed, UUID ta) {
    jdbc.sql("update lab_constraints set text = ?, deduction = ? where lab_id = ? and code = ?")
        .params(changed.text(), changed.deduction(), lab, old.code())
        .update();
    cancelFindings(lab, old.code(), record(lab, old.code(), "change", old, changed, ta));
    // The checker grades the constraints without a finding again, so only this one.
    jdbc.sql(
            """
            update check_jobs j set finished_at = null, enqueued_at = clock_timestamp()
            from submissions s
            where s.id = j.submission_id and s.lab_id = ? and j.finished_at is not null
            """)
        .param(lab)
        .update();
  }

  void delete(UUID lab, LabRequestParser.Constraint old, UUID ta) {
    jdbc.sql("delete from lab_constraints where lab_id = ? and code = ?")
        .params(lab, old.code())
        .update();
    cancelFindings(lab, old.code(), record(lab, old.code(), "delete", old, null, ta));
  }

  private UUID record(
      UUID lab,
      String code,
      String action,
      LabRequestParser.Constraint old,
      LabRequestParser.Constraint changed,
      UUID ta) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into constraint_edits
              (id, lab_id, constraint_code, action, old_text, old_deduction, new_text,
               new_deduction, editor_id)
            values (:id, :lab, :code, :action, :oldText, :oldDeduction, :newText, :newDeduction,
                    :ta)
            """)
        .param("id", id)
        .param("lab", lab)
        .param("code", code)
        .param("action", action)
        .param("oldText", old == null ? null : old.text())
        .param("oldDeduction", old == null ? null : old.deduction())
        .param("newText", changed == null ? null : changed.text())
        .param("newDeduction", changed == null ? null : changed.deduction())
        .param("ta", ta)
        .update();
    return id;
  }

  /** Moves the findings of the constraint and their decisions out of the review queue. */
  private void cancelFindings(UUID lab, String code, UUID edit) {
    jdbc.sql(
            """
            insert into cancelled_findings
              (edit_id, submission_id, constraint_code, verdict, source, evidence, reason,
               unsure_cause, model_call_id, created_at)
            select :edit, f.submission_id, f.constraint_code, f.verdict, f.source, f.evidence,
                   f.reason, f.unsure_cause, f.model_call_id, f.created_at
            from findings f join submissions s on s.id = f.submission_id
            where s.lab_id = :lab and f.constraint_code = :code
            """)
        .param("edit", edit)
        .param("lab", lab)
        .param("code", code)
        .update();
    jdbc.sql(
            """
            insert into cancelled_finding_reviews
              (id, edit_id, submission_id, constraint_code, reviewer_id, decision,
               proposed_verdict, final_verdict, evidence, reason, reviewed_at)
            select r.id, :edit, r.submission_id, r.constraint_code, r.reviewer_id, r.decision,
                   r.proposed_verdict, r.final_verdict, r.evidence, r.reason, r.reviewed_at
            from finding_reviews r join submissions s on s.id = r.submission_id
            where s.lab_id = :lab and r.constraint_code = :code
            """)
        .param("edit", edit)
        .param("lab", lab)
        .param("code", code)
        .update();
    jdbc.sql(
            """
            delete from findings f using submissions s
            where s.id = f.submission_id and s.lab_id = ? and f.constraint_code = ?
            """)
        .params(lab, code)
        .update();
    // The 10% sample was drawn from other verdicts: it is drawn again after the new check.
    jdbc.sql("update labs set review_sampled_at = null where id = ?").param(lab).update();
  }

  /** Oldest first; {@code since} leaves out the edits before the lab opened. */
  List<Edit> edits(UUID lab, Instant since) {
    return jdbc
        .sql(
            """
            select e.*, u.display_name as editor_name
            from constraint_edits e join users u on u.id = e.editor_id
            where e.lab_id = ? order by e.edited_at, e.id
            """)
        .param(lab)
        .query((row, n) ->
            new Edit(
                row.getObject("id", UUID.class),
                row.getString("constraint_code"),
                row.getString("action"),
                row.getString("old_text"),
                row.getBigDecimal("old_deduction"),
                row.getString("new_text"),
                row.getBigDecimal("new_deduction"),
                row.getString("editor_name"),
                row.getTimestamp("edited_at").toInstant()))
        .list()
        .stream()
        .filter(edit -> since == null || !edit.editedAt().isBefore(since))
        .toList();
  }
}
