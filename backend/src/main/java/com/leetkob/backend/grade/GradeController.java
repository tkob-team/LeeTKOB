package com.leetkob.backend.grade;

import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ProblemType;
import com.leetkob.backend.problem.TextRules;
import com.leetkob.backend.submission.CountedSubmissionSql;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Published grade corrections with a required reason and immutable history. */
@RestController
@Transactional
class GradeController {

  record Request(BigDecimal score, String reason) {}

  record Adjustment(
      long id,
      BigDecimal previousScore,
      BigDecimal score,
      UUID reviewerId,
      String reviewerName,
      String reason,
      Instant adjustedAt) {}

  record Grade(UUID submissionId, UUID studentId, BigDecimal score, List<Adjustment> adjustments) {}

  private final JdbcClient jdbc;

  GradeController(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @GetMapping("/labs/{labId}/grades")
  ResponseEntity<List<Grade>> list(@PathVariable String labId, @AuthenticationPrincipal Jwt jwt) {
    UUID ta = actor(jwt);
    UUID lab = uuid(labId);
    lockPublishedLab(lab, ta);
    return response(grades(lab));
  }

  @PostMapping("/labs/{labId}/submissions/{submissionId}/grade-adjustments")
  ResponseEntity<Grade> adjust(
      @PathVariable String labId,
      @PathVariable String submissionId,
      @RequestBody Request request,
      @AuthenticationPrincipal Jwt jwt) {
    UUID ta = actor(jwt);
    UUID lab = uuid(labId);
    UUID submission = uuid(submissionId);
    lockPublishedLab(lab, ta);
    Grade found =
        grades(lab).stream()
            .filter(g -> g.submissionId().equals(submission))
            .findFirst()
            .orElseThrow(() ->
                new ApiException(
                    ProblemType.SUBMISSION_NOT_FOUND, "Counted submission not found."));
    if (request == null
        || request.score() == null
        || request.score().signum() < 0
        || request.score().compareTo(BigDecimal.TEN) > 0
        || request.score().stripTrailingZeros().scale() > 2
        || request.reason() == null
        || request.reason().isBlank()
        || request.reason().length() > 2000
        || TextRules.hasControlCharacter(request.reason())) {
      throw new ApiException(
          ProblemType.INVALID_REQUEST,
          "A score from 0 to 10 with at most two decimals and a reason are required.");
    }
    jdbc.sql(
            """
            insert into grade_adjustments (submission_id, reviewer_id, previous_score, score, reason)
            values (?, ?, ?, ?, ?)
            """)
        .params(submission, ta, found.score(), request.score(), request.reason().trim())
        .update();
    return response(
        grades(lab).stream()
            .filter(g -> g.submissionId().equals(submission))
            .findFirst()
            .orElseThrow());
  }

  private List<Grade> grades(UUID lab) {
    return jdbc.sql(
            CountedSubmissionSql.withCountedSubmissionsForLab(
                "select c.id, c.student_id, "
                    + PublishedGradeSql.score("c.id", "c.lab_id")
                    + " as score from counted_submissions c order by c.student_id, c.id"))
        .param("lab", lab)
        .query((row, number) ->
            new Grade(
                row.getObject("id", UUID.class),
                row.getObject("student_id", UUID.class),
                row.getBigDecimal("score"),
                history(row.getObject("id", UUID.class))))
        .list();
  }

  private List<Adjustment> history(UUID submission) {
    return jdbc.sql(
            """
            select a.*, u.display_name as reviewer_name
            from grade_adjustments a join users u on u.id = a.reviewer_id
            where a.submission_id = ? order by a.id desc
            """)
        .param(submission)
        .query((row, index) ->
            new Adjustment(
                row.getLong("id"),
                row.getBigDecimal("previous_score"),
                row.getBigDecimal("score"),
                row.getObject("reviewer_id", UUID.class),
                row.getString("reviewer_name"),
                row.getString("reason"),
                row.getTimestamp("adjusted_at").toInstant()))
        .list();
  }

  private UUID actor(Jwt jwt) {
    UUID user = uuid(jwt.getSubject());
    String role =
        jdbc.sql("select role from users where id = ?")
            .param(user)
            .query(String.class)
            .optional()
            .orElseThrow(() ->
                new ApiException(ProblemType.UNAUTHENTICATED, "The token's user does not exist."));
    if (!role.equals(jwt.getClaimAsString("role"))) {
      throw new ApiException(ProblemType.UNAUTHENTICATED, "The user's role has changed.");
    }
    if (!"TA".equals(role)) {
      throw new ApiException(ProblemType.FORBIDDEN_ROLE, "Only the class TA can correct grades.");
    }
    return user;
  }

  private void lockPublishedLab(UUID lab, UUID ta) {
    boolean published =
        jdbc.sql(
                """
                select l.published_at is not null from labs l
                join class_tas t on t.class_id = l.class_id
                where l.id = ? and t.user_id = ? for update of l
                """)
            .params(lab, ta)
            .query(Boolean.class)
            .optional()
            .orElseThrow(() -> new ApiException(ProblemType.LAB_NOT_FOUND, "Lab not found."));
    if (!published) {
      throw new ApiException(
          ProblemType.LAB_NOT_PUBLISHED, "Publish grades before correcting them.");
    }
  }

  private static UUID uuid(String value) {
    try {
      UUID id = UUID.fromString(value);
      if (id.toString().equalsIgnoreCase(value)) {
        return id;
      }
    } catch (IllegalArgumentException ignored) {
      // Canonical UUIDs only.
    }
    throw new ApiException(ProblemType.INVALID_REQUEST, "The identifier must be a UUID.");
  }

  private static <T> ResponseEntity<T> response(T body) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
  }
}
