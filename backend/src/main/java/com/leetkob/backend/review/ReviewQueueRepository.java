package com.leetkob.backend.review;

import com.leetkob.backend.submission.CountedSubmissionSql;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL for the TA review queue: counted submissions (FAQ-02) with their findings. */
@Repository
class ReviewQueueRepository {

  /** A lab the TA may review. */
  record Lab(UUID id, boolean provisional, Instant publishedAt, boolean reviewSampled) {}

  /**
   * One (submission, constraint) row; constraint fields are null without constraints. {@code
   * counted} is false for an earlier AC submission of the same student.
   */
  record Row(
      UUID submissionId,
      boolean counted,
      UUID studentId,
      String displayName,
      Instant submittedAt,
      String judgeStatus,
      String verdict,
      String limitCause,
      String code,
      String text,
      BigDecimal deduction,
      String findingVerdict,
      String source,
      String evidence,
      String reason,
      String unsureCause,
      boolean queuedForReview,
      boolean sampledForReview,
      UUID reviewId,
      String reviewDecision,
      String reviewFinalVerdict,
      String reviewEvidence,
      String reviewReason,
      Instant reviewReviewedAt) {}

  /**
   * Counted submissions of current class members: the latest one before the deadline (FAQ-02). With
   * {@code :earlier}, also every other AC submission of the same student before the deadline,
   * marked {@code counted = false}.
   */
  private static final String COUNTED =
      CountedSubmissionSql.withCountedSubmissionsForLab(
          """
          , eligible as (
            select s.id, s.student_id, s.submitted_at,
              cs.id is not null as counted
            from submissions s
            join labs l on l.id = s.lab_id
            join class_members m on m.class_id = l.class_id and m.user_id = s.student_id
            left join counted_submissions cs on cs.id = s.id
            where s.lab_id = :lab and s.submitted_at < l.due_at
          ),
          counted as (
            select e.* from eligible e
            where e.counted or (cast(:earlier as boolean) and exists (
              select 1 from judge_jobs j
              where j.submission_id = e.id and j.result ->> 'verdict' = 'AC'))
          ),
          ranked as (
            select c.*, exists (
              select 1 from findings f
              join lab_constraints lc on lc.lab_id = :lab and lc.code = f.constraint_code
              where f.submission_id = c.id and f.queued_for_review
                and not exists (
                  select 1 from finding_reviews r
                  where r.submission_id = f.submission_id
                    and r.constraint_code = f.constraint_code)
            ) as has_pending_review
            from counted c
          )
          """);

  /** One page of submissions joined with every constraint and its finding. */
  private static final String PAGE =
      """
      , paged as (
        select * from ranked
        order by counted desc, has_pending_review desc, submitted_at, id
        limit :size offset :offset
      )
      select p.id, p.counted, p.student_id, u.display_name, p.submitted_at,
        case when j.finished_at is not null then 'completed'
             when j.lease_expires_at > statement_timestamp() then 'grading'
             else 'queued' end as judge_status,
        j.result ->> 'verdict' as verdict,
        (select t ->> 'cause'
         from jsonb_array_elements(j.result -> 'tests') with ordinality as e(t, n)
         where t ->> 'verdict' <> 'AC' order by n limit 1) as limit_cause,
        lc.code, lc.text, lc.deduction,
        f.verdict as finding_verdict, f.source, f.evidence::text as evidence,
        f.reason, f.unsure_cause,
        coalesce(f.queued_for_review, false) as queued_for_review,
        coalesce(f.sampled_for_review, false) as sampled_for_review,
        lr.id as review_id, lr.decision as review_decision,
        lr.final_verdict as review_final_verdict, lr.evidence::text as review_evidence,
        lr.reason as review_reason, lr.reviewed_at as review_reviewed_at
      from paged p
      join users u on u.id = p.student_id
      left join judge_jobs j on j.submission_id = p.id
      left join lab_constraints lc on lc.lab_id = :lab
      left join findings f on f.submission_id = p.id and f.constraint_code = lc.code
      left join lateral (
        select r.id, r.decision, r.final_verdict, r.evidence, r.reason, r.reviewed_at
        from finding_reviews r
        where r.submission_id = f.submission_id and r.constraint_code = f.constraint_code
        order by r.reviewed_at desc, r.id desc
        limit 1
      ) lr on true
      order by p.counted desc, p.has_pending_review desc, p.submitted_at, p.id, lc.ordinal, lc.code
      """;

  private final JdbcClient jdbc;

  ReviewQueueRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  Optional<String> role(UUID userId) {
    return jdbc.sql("select role from users where id = ?")
        .param(userId)
        .query(String.class)
        .optional();
  }

  /** The stored source of a submission of the lab, or empty if the lab has no such submission. */
  Optional<String> sourceOf(UUID labId, UUID submissionId) {
    return jdbc.sql("select code from submissions where id = ? and lab_id = ?")
        .params(submissionId, labId)
        .query(String.class)
        .optional();
  }

  /** Model use of one lab's submissions, read from what the checker stored. */
  record ModelUsage(
      long submissions,
      long submissionsSentToModel,
      long modelCalls,
      BigDecimal modelCallCostUsd,
      long attempts,
      long attemptsWithoutPrice,
      BigDecimal attemptCostUsd) {}

  ModelUsage modelUsage(UUID labId) {
    return jdbc.sql(
            """
            with lab_submissions as (select id from submissions where lab_id = :lab),
            calls as (
              select count(*) as calls, count(distinct c.submission_id) as submissions,
                coalesce(sum(c.cost_usd), 0) as cost
              from model_calls c join lab_submissions s on s.id = c.submission_id
            ),
            attempts as (
              select count(*) as attempts,
                count(*) filter (where a.estimated_cost_usd is null) as unpriced,
                coalesce(sum(a.estimated_cost_usd), 0) as cost
              from checker_model_attempts a join lab_submissions s on s.id = a.submission_id
            )
            select (select count(*) from lab_submissions) as submissions,
              calls.submissions as sent, calls.calls, calls.cost as call_cost,
              attempts.attempts, attempts.unpriced, attempts.cost as attempt_cost
            from calls, attempts
            """)
        .param("lab", labId)
        .query((rs, row) ->
            new ModelUsage(
                rs.getLong("submissions"),
                rs.getLong("sent"),
                rs.getLong("calls"),
                rs.getBigDecimal("call_cost"),
                rs.getLong("attempts"),
                rs.getLong("unpriced"),
                rs.getBigDecimal("attempt_cost")))
        .single();
  }

  Optional<Lab> labForTa(UUID labId, UUID taId) {
    return jdbc.sql(
            """
            select l.id, statement_timestamp() < l.due_at as provisional,
              l.published_at, l.review_sampled_at is not null as review_sampled
            from labs l
            join class_tas t on t.class_id = l.class_id
            where l.id = ? and t.user_id = ?
            """)
        .params(labId, taId)
        .query((rs, row) ->
            new Lab(
                rs.getObject("id", UUID.class),
                rs.getBoolean("provisional"),
                rs.getTimestamp("published_at") == null
                    ? null
                    : rs.getTimestamp("published_at").toInstant(),
                rs.getBoolean("review_sampled")))
        .optional();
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

  long count(UUID labId, boolean earlier) {
    return jdbc.sql(COUNTED + "select count(*) from ranked")
        .param("lab", labId)
        .param("earlier", earlier)
        .query(Long.class)
        .single();
  }

  List<Row> page(UUID labId, boolean earlier, int page, int size) {
    return jdbc.sql(COUNTED + PAGE)
        .param("lab", labId)
        .param("earlier", earlier)
        .param("size", size)
        .param("offset", (long) page * size)
        .query((rs, row) ->
            new Row(
                rs.getObject("id", UUID.class),
                rs.getBoolean("counted"),
                rs.getObject("student_id", UUID.class),
                rs.getString("display_name"),
                rs.getTimestamp("submitted_at").toInstant(),
                rs.getString("judge_status"),
                rs.getString("verdict"),
                rs.getString("limit_cause"),
                rs.getString("code"),
                rs.getString("text"),
                rs.getBigDecimal("deduction"),
                rs.getString("finding_verdict"),
                rs.getString("source"),
                rs.getString("evidence"),
                rs.getString("reason"),
                rs.getString("unsure_cause"),
                rs.getBoolean("queued_for_review"),
                rs.getBoolean("sampled_for_review"),
                rs.getObject("review_id", UUID.class),
                rs.getString("review_decision"),
                rs.getString("review_final_verdict"),
                rs.getString("review_evidence"),
                rs.getString("review_reason"),
                rs.getTimestamp("review_reviewed_at") == null
                    ? null
                    : rs.getTimestamp("review_reviewed_at").toInstant()))
        .list();
  }
}
