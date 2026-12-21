package com.leetkob.backend.submission;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.leetkob.backend.judge.JudgeQueue;
import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ProblemType;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** SQL access for users, class membership, labs and submissions. */
@Repository
class SubmissionRepository {

  /** A lab as seen by a member of its class. */
  record Lab(UUID id, Instant opensAt, Instant dueAt) {}

  /** A stored submission. */
  record Stored(
      UUID id, UUID labId, UUID studentId, String code, int sizeBytes, Instant submittedAt) {}

  /**
   * A lab in the student's lab list (get-student-judge-status.md 1.1.0). Times are RFC 3339 UTC
   * with milliseconds; {@code latestVerdict} is the judge verdict of the latest on-time submission,
   * null while it is queued or grading or when there is none. The statement is never included.
   */
  record StudentLab(
      UUID id,
      String title,
      UUID latestSubmissionId,
      String opensAt,
      String dueAt,
      String latestVerdict,
      boolean published,
      @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal score) {}

  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);
  private static final TypeReference<List<Evidence>> EVIDENCE = new TypeReference<>() {};

  record Evidence(int line, String text) {}

  record Deduction(
      String code, String text, BigDecimal deduction, List<Evidence> evidence, String reason) {}

  record Status(
      UUID id,
      String status,
      boolean counted,
      JudgeQueue.Verdict verdict,
      List<JudgeQueue.TestResult> tests,
      @JsonInclude(JsonInclude.Include.NON_NULL) String publishedAt,
      @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal score,
      @JsonInclude(JsonInclude.Include.NON_NULL) List<Deduction> deductions) {}

  private final JdbcClient jdbc;
  private final JsonMapper json;

  SubmissionRepository(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  boolean userExists(UUID userId) {
    return jdbc.sql("select count(*) from users where id = ?")
            .param(userId)
            .query(Integer.class)
            .single()
        > 0;
  }

  void lockStudent(UUID studentId) {
    jdbc.sql("select id from users where id = ? for no key update")
        .param(studentId)
        .query(UUID.class)
        .optional()
        .orElseThrow(() ->
            new ApiException(ProblemType.UNAUTHENTICATED, "The token's user does not exist."));
  }

  boolean hasPendingJob(UUID studentId, UUID labId) {
    return jdbc.sql(
            """
            select exists (
              select 1 from submissions s
              join judge_jobs j on j.submission_id = s.id
              where s.student_id = ? and s.lab_id = ? and j.finished_at is null
            )
            """)
        .params(studentId, labId)
        .query(Boolean.class)
        .single();
  }

  Optional<Instant> oldestOfLatestSubmissions(UUID studentId, UUID labId, int limit) {
    return jdbc.sql(
            """
            select submitted_at
            from submissions
            where student_id = ? and lab_id = ?
            order by submitted_at desc
            limit 1 offset ?
            """)
        .params(studentId, labId, limit - 1)
        .query((row, index) -> row.getTimestamp("submitted_at").toInstant())
        .optional();
  }

  Optional<Lab> findLabForMember(UUID labId, UUID userId) {
    return jdbc.sql(
            """
            select l.id, l.opens_at, l.due_at
            from labs l
            join class_members m on m.class_id = l.class_id
            where l.id = ? and m.user_id = ?
            """)
        .params(labId, userId)
        .query((rs, row) ->
            new Lab(
                rs.getObject("id", UUID.class),
                rs.getTimestamp("opens_at").toInstant(),
                rs.getTimestamp("due_at").toInstant()))
        .optional();
  }

  Optional<Stored> find(UUID studentId, String key) {
    return jdbc.sql(
            """
            select id, lab_id, student_id, code, size_bytes, submitted_at
            from submissions
            where student_id = ? and idempotency_key = ?
            """)
        .params(studentId, key)
        .query((rs, row) ->
            new Stored(
                rs.getObject("id", UUID.class),
                rs.getObject("lab_id", UUID.class),
                rs.getObject("student_id", UUID.class),
                rs.getString("code"),
                rs.getInt("size_bytes"),
                rs.getTimestamp("submitted_at").toInstant()))
        .optional();
  }

  List<StudentLab> labsForStudent(UUID studentId) {
    return jdbc.sql(
            CountedSubmissionSql.withCountedSubmissionsForStudent(
                """
                select l.id, l.title, l.opens_at, l.due_at, latest.id as latest_submission,
                  case when j.finished_at is not null then j.result ->> 'verdict' end
                    as latest_verdict,
                  l.published_at is not null as published,
                  case
                    when l.published_at is null or latest.id is null then null
                    when j.result ->> 'verdict' <> 'AC' or j.result ->> 'verdict' is null then 0::numeric
                    else greatest(0::numeric, 10::numeric - coalesce((
                      select sum(lc.deduction)
                      from lab_constraints lc
                      join findings f on f.submission_id = latest.id and f.constraint_code = lc.code
                      left join lateral (
                        select r.final_verdict
                        from finding_reviews r
                        where r.submission_id = f.submission_id and r.constraint_code = f.constraint_code
                        order by r.reviewed_at desc, r.id desc
                        limit 1
                      ) lr on true
                      where lc.lab_id = l.id
                        and coalesce(lr.final_verdict, f.verdict) = 'violation'
                        and not exists (
                          select 1 from deduction_appeals a
                          join appeal_resolutions ar on ar.appeal_id = a.id
                          where a.submission_id = f.submission_id
                            and a.constraint_code = f.constraint_code and ar.decision = 'accept')
                    ), 0::numeric))
                  end as score
                from labs l
                join class_members m on m.class_id = l.class_id
                left join counted_submissions latest
                  on latest.lab_id = l.id and latest.student_id = m.user_id
                left join judge_jobs j on j.submission_id = latest.id
                where m.user_id = :student
                order by l.opens_at desc, l.id
                """))
        .param("student", studentId)
        .query((row, number) ->
            new StudentLab(
                row.getObject("id", UUID.class),
                row.getString("title"),
                row.getObject("latest_submission", UUID.class),
                TIME.format(row.getTimestamp("opens_at").toInstant()),
                TIME.format(row.getTimestamp("due_at").toInstant()),
                row.getString("latest_verdict"),
                row.getBoolean("published"),
                row.getBigDecimal("score")))
        .list();
  }

  Optional<Status> status(UUID labId, UUID submissionId, UUID studentId) {
    return jdbc.sql(
            CountedSubmissionSql.withCountedSubmissionsForLab(
                """
                select s.id, j.result::text as result_json, l.published_at,
                  case when j.finished_at is not null then 'completed'
                       when j.lease_expires_at > statement_timestamp() then 'grading'
                       else 'queued' end as status,
                  counted.id is not null as counted
                from submissions s
                join labs l on l.id = s.lab_id
                join class_members m on m.class_id = l.class_id and m.user_id = s.student_id
                left join judge_jobs j on j.submission_id = s.id
                left join counted_submissions counted on counted.id = s.id
                where s.lab_id = :lab and s.id = :submission and s.student_id = :student
                """))
        .param("lab", labId)
        .param("submission", submissionId)
        .param("student", studentId)
        .query((row, number) -> {
          String stored = row.getString("result_json");
          JudgeQueue.Result result =
              stored == null ? null : json.readValue(stored, JudgeQueue.Result.class);
          boolean counted = row.getBoolean("counted");
          Timestamp publishedAtTs = row.getTimestamp("published_at");
          String publishedAt = null;
          BigDecimal score = null;
          List<Deduction> deductions = null;
          if (counted && publishedAtTs != null) {
            publishedAt = TIME.format(publishedAtTs.toInstant());
            if (result != null && result.verdict() == JudgeQueue.Verdict.AC) {
              deductions = finalDeductions(labId, submissionId);
              BigDecimal total =
                  deductions.stream()
                      .map(Deduction::deduction)
                      .reduce(BigDecimal.ZERO, BigDecimal::add);
              score = BigDecimal.TEN.subtract(total).max(BigDecimal.ZERO);
            } else {
              deductions = List.of();
              score = BigDecimal.ZERO;
            }
          }
          return new Status(
              row.getObject("id", UUID.class),
              row.getString("status"),
              counted,
              result == null ? null : result.verdict(),
              result == null ? List.of() : result.tests(),
              publishedAt,
              score,
              deductions);
        })
        .optional();
  }

  private List<Deduction> finalDeductions(UUID labId, UUID submissionId) {
    return jdbc.sql(
            """
            select lc.code, lc.text, lc.deduction,
              lr.evidence::text as evidence, lr.reason
            from lab_constraints lc
            join findings f on f.submission_id = ? and f.constraint_code = lc.code
            left join lateral (
              select r.final_verdict, r.evidence, r.reason
              from finding_reviews r
              where r.submission_id = f.submission_id and r.constraint_code = f.constraint_code
              order by r.reviewed_at desc, r.id desc
              limit 1
            ) lr on true
            where lc.lab_id = ?
              and coalesce(lr.final_verdict, f.verdict) = 'violation'
              and not exists (
                select 1 from deduction_appeals a
                join appeal_resolutions ar on ar.appeal_id = a.id
                where a.submission_id = f.submission_id
                  and a.constraint_code = f.constraint_code and ar.decision = 'accept')
            order by lc.ordinal, lc.code
            """)
        .params(submissionId, labId)
        .query((row, number) ->
            new Deduction(
                row.getString("code"),
                row.getString("text"),
                row.getBigDecimal("deduction"),
                row.getString("evidence") == null
                    ? List.of()
                    : json.readValue(row.getString("evidence"), EVIDENCE),
                row.getString("reason")))
        .list();
  }

  /**
   * Inserts the submission and its grading job atomically unless the student already used the key.
   * A concurrent insert with the same key waits for the winner and then inserts neither row.
   *
   * @return true if a row was inserted
   */
  boolean insertIfAbsent(Stored submission, String key) {
    return jdbc.sql(
                """
                with created as (
                  insert into submissions
                    (id, lab_id, student_id, idempotency_key, code, size_bytes, submitted_at)
                  values (?, ?, ?, ?, ?, ?, ?)
                  on conflict (student_id, idempotency_key) do nothing
                  returning id, submitted_at
                )
                insert into judge_jobs (submission_id, enqueued_at)
                select id, submitted_at from created
                """)
            .params(
                submission.id(),
                submission.labId(),
                submission.studentId(),
                key,
                submission.code(),
                submission.sizeBytes(),
                Timestamp.from(submission.submittedAt()))
            .update()
        == 1;
  }
}
