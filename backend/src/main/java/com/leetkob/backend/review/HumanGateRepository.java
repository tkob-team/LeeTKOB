package com.leetkob.backend.review;

import com.leetkob.backend.submission.CountedSubmissionSql;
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

  record Finding(String proposedVerdict) {}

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
            CountedSubmissionSql.withCountedSubmissionsForLab(
                """
                select coalesce(lr.final_verdict, f.verdict) as current_verdict from findings f
                join counted_submissions c on c.id = f.submission_id
                left join lateral (
                  select r.final_verdict
                  from finding_reviews r
                  where r.submission_id = f.submission_id
                    and r.constraint_code = f.constraint_code
                  order by r.reviewed_at desc, r.id desc
                  limit 1
                ) lr on true
                where c.lab_id = :lab
                  and f.submission_id = :submission and f.constraint_code = :constraint
                """))
        .param("lab", labId)
        .param("submission", submissionId)
        .param("constraint", constraintCode)
        .query((row, number) -> new Finding(row.getString("current_verdict")))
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
            CountedSubmissionSql.withCountedSubmissionsForLab(
                """
                select count(*) from findings f
                join counted_submissions c on c.id = f.submission_id
                where c.lab_id = :lab
                  and f.queued_for_review and not exists (
                  select 1 from finding_reviews r
                  where r.submission_id = f.submission_id
                    and r.constraint_code = f.constraint_code)
                """))
        .param("lab", labId)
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
