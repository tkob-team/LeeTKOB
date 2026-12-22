package com.leetkob.backend.appeal;

import com.leetkob.backend.submission.CountedSubmissionSql;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Persistence for immutable appeal creation and resolution events. */
@Repository
class AppealRepository {

  record Lab(Instant publishedAt) {}

  record Evidence(int line, String text) {}

  record Appeal(
      UUID id,
      UUID submissionId,
      String constraintCode,
      UUID studentId,
      String reason,
      Instant createdAt,
      String status,
      UUID reviewerId,
      String reviewerName,
      String resolutionReason,
      Instant resolvedAt,
      String constraintText,
      BigDecimal deduction,
      List<Evidence> evidence,
      String reviewReason) {}

  private final JdbcClient jdbc;
  private final JsonMapper json;

  AppealRepository(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  Optional<String> role(UUID user) {
    return jdbc.sql("select role from users where id = ?")
        .param(user)
        .query(String.class)
        .optional();
  }

  Optional<Lab> lab(UUID lab, UUID actor, boolean ta) {
    String membership = ta ? "class_tas" : "class_members";
    return jdbc.sql(
            "select l.published_at from labs l join "
                + membership
                + " m on m.class_id = l.class_id where l.id = ? and m.user_id = ? for update of l")
        .params(lab, actor)
        .query((row, index) ->
            new Lab(row.getTimestamp(1) == null ? null : row.getTimestamp(1).toInstant()))
        .optional();
  }

  boolean ownsCounted(UUID lab, UUID submission, UUID student) {
    return jdbc.sql(
            CountedSubmissionSql.withCountedSubmissionsForLab(
                "select exists (select 1 from counted_submissions where id = :submission "
                    + "and student_id = :student)"))
        .param("lab", lab)
        .param("submission", submission)
        .param("student", student)
        .query(Boolean.class)
        .single();
  }

  boolean hasDeduction(UUID lab, UUID submission, String code) {
    return jdbc.sql(
            """
            select exists (
              select 1 from findings f
              join submissions s on s.id = f.submission_id
              join lab_constraints lc on lc.lab_id = s.lab_id and lc.code = f.constraint_code
              join judge_jobs j on j.submission_id = s.id
              left join lateral (
                select r.final_verdict from finding_reviews r
                where r.submission_id = f.submission_id and r.constraint_code = f.constraint_code
                order by r.reviewed_at desc, r.id desc limit 1
              ) lr on true
              where s.lab_id = ? and s.id = ? and f.constraint_code = ?
                and j.finished_at is not null and j.result ->> 'verdict' = 'AC'
                and coalesce(lr.final_verdict, f.verdict) = 'violation'
            )
            """)
        .params(lab, submission, code)
        .query(Boolean.class)
        .single();
  }

  boolean windowOpen(UUID lab) {
    return jdbc.sql(
            """
            select clock_timestamp() >= published_at
              and clock_timestamp() < published_at + interval '7 days'
            from labs where id = ?
            """)
        .param(lab)
        .query(Boolean.class)
        .single();
  }

  boolean exists(UUID submission, String code) {
    return jdbc.sql(
            "select exists (select 1 from deduction_appeals "
                + "where submission_id = ? and constraint_code = ?)")
        .params(submission, code)
        .query(Boolean.class)
        .single();
  }

  boolean create(UUID id, UUID lab, UUID submission, String code, UUID student, String reason) {
    return jdbc.sql(
                """
                with admission as materialized (select clock_timestamp() as admitted_at)
                insert into deduction_appeals
                  (id, submission_id, constraint_code, student_id, reason, created_at)
                select ?, ?, ?, ?, ?, a.admitted_at
                from admission a cross join labs l
                where l.id = ? and a.admitted_at >= l.published_at
                  and a.admitted_at < l.published_at + interval '7 days'
                """)
            .params(id, submission, code, student, reason, lab)
            .update()
        == 1;
  }

  void resolve(UUID appeal, UUID ta, String decision, String reason) {
    jdbc.sql(
            """
            insert into appeal_resolutions (appeal_id, reviewer_id, decision, reason)
            values (?, ?, ?, ?)
            """)
        .params(appeal, ta, decision, reason)
        .update();
  }

  List<Appeal> list(UUID lab, UUID submission) {
    return jdbc.sql(
            """
            select a.*, r.reviewer_id, u.display_name as reviewer_name, r.reason as resolution_reason, r.resolved_at,
              case r.decision when 'accept' then 'accepted' when 'reject' then 'rejected'
                else 'pending' end as status,
              lc.text as constraint_text, lc.deduction, coalesce(lr.evidence, f.evidence)::text as evidence,
              coalesce(lr.reason, f.reason) as review_reason
            from deduction_appeals a
            join submissions s on s.id = a.submission_id
            join lab_constraints lc on lc.lab_id = s.lab_id and lc.code = a.constraint_code
            join findings f on f.submission_id = a.submission_id and f.constraint_code = a.constraint_code
            left join lateral (
              select fr.evidence, fr.reason from finding_reviews fr
              where fr.submission_id = a.submission_id and fr.constraint_code = a.constraint_code
              order by fr.reviewed_at desc, fr.id desc limit 1
            ) lr on true
            left join appeal_resolutions r on r.appeal_id = a.id
            left join users u on u.id = r.reviewer_id
            where s.lab_id = :lab and (cast(:submission as uuid) is null or a.submission_id = :submission)
            order by a.created_at, a.id
            """)
        .param("lab", lab)
        .param("submission", submission)
        .query((row, index) ->
            new Appeal(
                row.getObject("id", UUID.class),
                row.getObject("submission_id", UUID.class),
                row.getString("constraint_code"),
                row.getObject("student_id", UUID.class),
                row.getString("reason"),
                row.getTimestamp("created_at").toInstant(),
                row.getString("status"),
                row.getObject("reviewer_id", UUID.class),
                row.getString("reviewer_name"),
                row.getString("resolution_reason"),
                row.getTimestamp("resolved_at") == null
                    ? null
                    : row.getTimestamp("resolved_at").toInstant(),
                row.getString("constraint_text"),
                row.getBigDecimal("deduction"),
                json.readValue(row.getString("evidence"), new TypeReference<List<Evidence>>() {}),
                row.getString("review_reason")))
        .list();
  }
}
