package com.leetkob.backend.review;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** PostgreSQL adapter for review decisions, pass sampling and irreversible publication. */
@Repository
class HumanGateRepository {

  record Lab(Instant dueAt, Instant publishedAt, Instant sampledAt) {}

  record Finding(String proposedVerdict, boolean queuedForReview) {}

  record ReviewEvent(
      UUID id,
      UUID submissionId,
      String constraintCode,
      UUID reviewerId,
      String decision,
      String proposedVerdict,
      String finalVerdict,
      List<Evidence> evidence,
      String reason,
      Instant reviewedAt) {}

  record Evidence(Integer line, String text) {}

  private final JdbcClient jdbc;

  HumanGateRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  Optional<String> role(UUID userId) {
    return jdbc.sql("select role from users where id = ?")
        .param(userId)
        .query(String.class)
        .optional();
  }

  Optional<Lab> labForTa(UUID labId, UUID taId) {
    return jdbc.sql(
            """
            select l.due_at, l.published_at, l.review_sampled_at
            from labs l
            join class_tas t on t.class_id = l.class_id
            where l.id = ? and t.user_id = ?
            for update of l
            """)
        .params(labId, taId)
        .query((row, number) ->
            new Lab(
                row.getTimestamp("due_at").toInstant(),
                row.getTimestamp("published_at") == null
                    ? null
                    : row.getTimestamp("published_at").toInstant(),
                row.getTimestamp("review_sampled_at") == null
                    ? null
                    : row.getTimestamp("review_sampled_at").toInstant()))
        .optional();
  }

  Optional<Finding> countedFinding(UUID labId, UUID submissionId, String constraintCode) {
    return jdbc.sql(
            """
            with counted as (
              select distinct on (s.student_id) s.id
              from submissions s
              join labs l on l.id = s.lab_id
              join class_members m on m.class_id = l.class_id and m.user_id = s.student_id
              where s.lab_id = ? and s.submitted_at < l.due_at
              order by s.student_id, s.submitted_at desc, s.id desc
            )
            select f.verdict, f.queued_for_review from findings f
            join counted c on c.id = f.submission_id
            where f.submission_id = ? and f.constraint_code = ?
            """)
        .params(labId, submissionId, constraintCode)
        .query((row, number) ->
            new Finding(row.getString("verdict"), row.getBoolean("queued_for_review")))
        .optional();
  }

  void appendReview(ReviewEvent event, String evidenceJson) {
    jdbc.sql(
            """
            insert into finding_reviews
              (id, submission_id, constraint_code, reviewer_id, decision, proposed_verdict,
               final_verdict, evidence, reason, reviewed_at)
            values (?, ?, ?, ?, ?, ?, ?, cast(? as jsonb), ?, ?)
            """)
        .params(
            event.id(),
            event.submissionId(),
            event.constraintCode(),
            event.reviewerId(),
            event.decision(),
            event.proposedVerdict(),
            event.finalVerdict(),
            evidenceJson,
            event.reason(),
            Timestamp.from(event.reviewedAt()))
        .update();
  }

  int pendingReviews(UUID labId) {
    return jdbc.sql(
            """
            with counted as (
              select distinct on (s.student_id) s.id
              from submissions s
              join labs l on l.id = s.lab_id
              join class_members m on m.class_id = l.class_id and m.user_id = s.student_id
              where s.lab_id = ? and s.submitted_at < l.due_at
              order by s.student_id, s.submitted_at desc, s.id desc
            )
            select count(*) from findings f
            join counted c on c.id = f.submission_id
            where f.queued_for_review and not exists (
              select 1 from finding_reviews r
              where r.submission_id = f.submission_id
                and r.constraint_code = f.constraint_code)
            """)
        .param(labId)
        .query(Integer.class)
        .single();
  }

  Instant publish(UUID labId, UUID taId) {
    return jdbc.sql(
            """
            update labs
            set published_at = coalesce(published_at, now()),
                published_by = coalesce(published_by, ?)
            where id = ?
            returning published_at
            """)
        .params(taId, labId)
        .query(Timestamp.class)
        .single()
        .toInstant();
  }
}
