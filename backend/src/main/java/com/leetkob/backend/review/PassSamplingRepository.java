package com.leetkob.backend.review;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** PostgreSQL adapter for deterministic pass sampling after a lab deadline. */
@Repository
class PassSamplingRepository {

  record Lab(Instant dueAt, Instant sampledAt) {}

  private final JdbcClient jdbc;

  PassSamplingRepository(JdbcClient jdbc) {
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
            select l.due_at, l.review_sampled_at
            from labs l
            join class_tas t on t.class_id = l.class_id
            where l.id = ? and t.user_id = ?
            for update of l
            """)
        .params(labId, taId)
        .query((row, number) ->
            new Lab(
                row.getTimestamp("due_at").toInstant(),
                row.getTimestamp("review_sampled_at") == null
                    ? null
                    : row.getTimestamp("review_sampled_at").toInstant()))
        .optional();
  }

  boolean hasIncompleteCountedResults(UUID labId) {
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
            select exists (
              select 1 from counted c
              left join judge_jobs j on j.submission_id = c.id
              where j.finished_at is null
                 or j.result ->> 'verdict' is null
                 or (j.result ->> 'verdict' = 'AC' and exists (
                   select 1 from lab_constraints lc
                   where lc.lab_id = ? and not exists (
                     select 1 from findings f
                     where f.submission_id = c.id and f.constraint_code = lc.code)))
            )
            """)
        .params(labId, labId)
        .query(Boolean.class)
        .single();
  }

  int samplePasses(UUID labId) {
    return jdbc.sql(
            """
            with counted as (
              select distinct on (s.student_id) s.id
              from submissions s
              join labs l on l.id = s.lab_id
              join class_members m on m.class_id = l.class_id and m.user_id = s.student_id
              where s.lab_id = :lab and s.submitted_at < l.due_at
              order by s.student_id, s.submitted_at desc, s.id desc
            ),
            eligible as (
              select f.submission_id, f.constraint_code,
                row_number() over (
                  order by hashtextextended(
                    f.submission_id::text || ':' || f.constraint_code,
                    (select review_sample_seed from labs where id = :lab)),
                    f.submission_id, f.constraint_code) as position,
                count(*) over () as pass_count
              from findings f
              join counted c on c.id = f.submission_id
              join judge_jobs j on j.submission_id = c.id
              where j.result ->> 'verdict' = 'AC' and f.verdict = 'pass'
            ),
            chosen as (
              select submission_id, constraint_code from eligible
              where position <= ceiling(pass_count * 0.10)
            )
            update findings f
            set queued_for_review = true, sampled_for_review = true
            from chosen c
            where f.submission_id = c.submission_id
              and f.constraint_code = c.constraint_code
              and not f.sampled_for_review
            """)
        .param("lab", labId)
        .update();
  }

  void markSampled(UUID labId) {
    jdbc.sql("update labs set review_sampled_at = coalesce(review_sampled_at, now()) where id = ?")
        .param(labId)
        .update();
  }

  int sampledCount(UUID labId) {
    return jdbc.sql(
            """
            select count(*) from findings f
            join submissions s on s.id = f.submission_id
            where s.lab_id = ? and f.sampled_for_review
            """)
        .param(labId)
        .query(Integer.class)
        .single();
  }
}
