package com.leetkob.backend.judge;

import com.leetkob.backend.telemetry.SubmissionSpan;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/** PostgreSQL implementation. Both state transitions are single SQL statements. */
@Repository
class PostgresJudgeQueue implements JudgeQueue {

  private final JdbcClient jdbc;
  private final JsonMapper json;

  PostgresJudgeQueue(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  @Override
  public Optional<Claim> claim(Duration lease) {
    long millis = lease.toMillis();
    if (millis < 1) {
      throw new IllegalArgumentException("The lease must be at least one millisecond.");
    }
    return jdbc.sql(
            """
            with candidate as (
              select submission_id
              from judge_jobs
              where finished_at is null
                and (lease_expires_at is null or lease_expires_at <= statement_timestamp())
              order by enqueued_at, submission_id
              limit 1
              for update skip locked
            )
            update judge_jobs j
            set lease_token = :token,
                first_claimed_at = coalesce(j.first_claimed_at, clock_timestamp()),
                lease_expires_at = clock_timestamp() + :millis * interval '1 millisecond'
            from candidate c
            join submissions s on s.id = c.submission_id
            where j.submission_id = c.submission_id
            returning j.submission_id, s.lab_id, s.code, j.lease_token,
                      j.enqueued_at, j.first_claimed_at
            """)
        .param("token", UUID.randomUUID())
        .param("millis", millis)
        .query((row, number) -> {
          UUID submission = row.getObject("submission_id", UUID.class);
          SubmissionSpan.queueWait(
              submission,
              row.getObject("enqueued_at", OffsetDateTime.class).toInstant(),
              row.getObject("first_claimed_at", OffsetDateTime.class).toInstant());
          return new Claim(
              submission,
              row.getObject("lab_id", UUID.class),
              row.getString("code"),
              row.getObject("lease_token", UUID.class));
        })
        .optional();
  }

  @Override
  public boolean renew(Claim claim, Duration lease) {
    long millis = lease.toMillis();
    if (millis < 1) {
      throw new IllegalArgumentException("The lease must be at least one millisecond.");
    }
    return jdbc.sql(
                """
                with locked as materialized (
                  select submission_id, lease_expires_at
                  from judge_jobs
                  where submission_id = :submissionId and lease_token = :token
                    and finished_at is null
                  for update
                ), renewal as materialized (
                  select submission_id, lease_expires_at, clock_timestamp() as renewed_at
                  from locked
                )
                update judge_jobs j
                set lease_expires_at = r.renewed_at + :millis * interval '1 millisecond'
                from renewal r
                where j.submission_id = r.submission_id and r.lease_expires_at > r.renewed_at
                """)
            .param("submissionId", claim.submissionId())
            .param("token", claim.leaseToken())
            .param("millis", millis)
            .update()
        == 1;
  }

  @Override
  public boolean complete(Claim claim, Result result) {
    return completeWithTiming(claim, result, null);
  }

  @Override
  public boolean complete(Claim claim, Result result, long gradingMillis) {
    return completeWithTiming(claim, result, gradingMillis);
  }

  @Override
  public void recordInfrastructureFailure(Claim claim) {
    jdbc.sql("insert into judge_infrastructure_failures (id, submission_id) values (?, ?)")
        .params(UUID.randomUUID(), claim.submissionId())
        .update();
  }

  private boolean completeWithTiming(Claim claim, Result result, Long gradingMillis) {
    return jdbc.sql(
            """
            with locked_job as materialized (
              select submission_id, lease_expires_at
              from judge_jobs
              where submission_id = :submissionId and lease_token = :token
                and finished_at is null
              for update
            ), completion as materialized (
              select submission_id, lease_expires_at, clock_timestamp() as completed_at
              from locked_job
            ), finished as (
              update judge_jobs j
              set result = cast(:result as jsonb), finished_at = c.completed_at,
                  grading_ms = :gradingMillis,
                  lease_token = null, lease_expires_at = null
              from completion c
              where j.submission_id = c.submission_id and c.lease_expires_at > c.completed_at
              returning j.submission_id, j.finished_at
            ), queued as (
              insert into check_jobs (submission_id, enqueued_at)
              select submission_id, finished_at from finished where :accepted
            )
            select exists (select 1 from finished)
            """)
        .param("result", json.writeValueAsString(result))
        .param("gradingMillis", gradingMillis, java.sql.Types.BIGINT)
        .param("submissionId", claim.submissionId())
        .param("token", claim.leaseToken())
        .param("accepted", result.verdict() == Verdict.AC)
        .query(Boolean.class)
        .single();
  }
}
