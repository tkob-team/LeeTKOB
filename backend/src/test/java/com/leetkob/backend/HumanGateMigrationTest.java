package com.leetkob.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** V6 stores the human-review gate and the irreversible lab publication time. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class HumanGateMigrationTest {

  @Autowired private JdbcClient jdbc;

  private UUID ta;
  private UUID lab;
  private UUID submission;

  @BeforeEach
  void seed() {
    jdbc.sql("truncate submissions, labs, class_members, class_tas, classes, users cascade")
        .update();
    ta = user("TA");
    final UUID student = user("STUDENT");
    UUID classId = UUID.randomUUID();
    lab = UUID.randomUUID();
    submission = UUID.randomUUID();
    jdbc.sql("insert into classes (id, name) values (?, 'Human gate')").param(classId).update();
    jdbc.sql("insert into class_tas values (?, ?)").params(classId, ta).update();
    jdbc.sql("insert into class_members values (?, ?)").params(classId, student).update();
    jdbc.sql(
            """
            insert into labs (id, class_id, opens_at, due_at)
            values (?, ?, now() - interval '2 days', now() - interval '1 day')
            """)
        .params(lab, classId)
        .update();
    jdbc.sql(
            """
            insert into submissions
              (id, lab_id, student_id, idempotency_key, code, size_bytes, submitted_at)
            values (?, ?, ?, ?, 'int main() {}', 13, now() - interval '2 days')
            """)
        .params(submission, lab, student, submission.toString())
        .update();
    jdbc.sql("insert into lab_constraints values (?, 'C1', 1, 'No sort', 3)").param(lab).update();
    jdbc.sql(
            """
            insert into findings
              (submission_id, constraint_code, verdict, source, evidence, reason)
            values (?, 'C1', 'violation', 'hard_rule',
                    '[{"line": 1, "text": "sort(a);"}]', 'uses banned sort')
            """)
        .param(submission)
        .update();
  }

  @Test
  void v6AddsTheReviewGateAndPublicationBoundary() {
    assertThat(
            jdbc.sql("select success from flyway_schema_history where version = '6'")
                .query(Boolean.class)
                .single())
        .isTrue();
    assertThat(
            jdbc.sql(
                    """
                    select queued_for_review || '/' || sampled_for_review
                    from findings where submission_id = ? and constraint_code = 'C1'
                    """)
                .param(submission)
                .query(String.class)
                .single())
        .isEqualTo("true/false");
    assertThat(
            jdbc.sql("select published_at is null and published_by is null from labs where id = ?")
                .param(lab)
                .query(Boolean.class)
                .single())
        .isTrue();
  }

  @Test
  void acceptsAnAppendOnlyReviewEventWithEvidenceForViolation() {
    jdbc.sql(
            """
            insert into finding_reviews
              (id, submission_id, constraint_code, reviewer_id, decision,
               proposed_verdict, final_verdict, evidence, reason)
            values (?, ?, 'C1', ?, 'accept', 'violation', 'violation',
                    '[{"line": 1, "text": "sort(a);"}]', 'Confirmed by TA')
            """)
        .params(UUID.randomUUID(), submission, ta)
        .update();

    assertThat(jdbc.sql("select count(*) from finding_reviews").query(Integer.class).single())
        .isEqualTo(1);
  }

  @Test
  void keepsQueueMembershipConsistentWhenTheCheckerChangesItsProposal() {
    jdbc.sql(
            """
            update findings set verdict = 'pass'
            where submission_id = ? and constraint_code = 'C1'
            """)
        .param(submission)
        .update();

    assertThat(queueFlags()).isEqualTo("false/false");

    jdbc.sql(
            """
            update findings set verdict = 'unsure'
            where submission_id = ? and constraint_code = 'C1'
            """)
        .param(submission)
        .update();

    assertThat(queueFlags()).isEqualTo("true/false");
  }

  @Test
  void reviewEventsCannotBeUpdatedOrDeleted() {
    UUID reviewId = UUID.randomUUID();
    jdbc.sql(
            """
            insert into finding_reviews
              (id, submission_id, constraint_code, reviewer_id, decision,
               proposed_verdict, final_verdict, evidence, reason)
            values (?, ?, 'C1', ?, 'accept', 'violation', 'violation',
                    '[{"line": 1, "text": "sort(a);"}]', 'Confirmed by TA')
            """)
        .params(reviewId, submission, ta)
        .update();

    assertThatThrownBy(() ->
            jdbc.sql("update finding_reviews set reason = 'Changed' where id = ?")
                .param(reviewId)
                .update())
        .isInstanceOf(DataAccessException.class);
    assertThatThrownBy(
            () -> jdbc.sql("delete from finding_reviews where id = ?").param(reviewId).update())
        .isInstanceOf(DataAccessException.class);
  }

  @Test
  void publicationTimeAndPublisherMustMoveTogether() {
    assertThatThrownBy(
            () -> jdbc.sql("update labs set published_at = now() where id = ?").param(lab).update())
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() ->
            jdbc.sql("update labs set published_by = ? where id = ?").params(ta, lab).update())
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void publishedLabCannotBeUnpublishedOrReattributed() {
    UUID otherTa = user("TA");
    jdbc.sql("update labs set published_at = now(), published_by = ? where id = ?")
        .params(ta, lab)
        .update();

    assertThatThrownBy(() ->
            jdbc.sql("update labs set published_at = null, published_by = null where id = ?")
                .param(lab)
                .update())
        .isInstanceOf(DataAccessException.class);
    assertThatThrownBy(() ->
            jdbc.sql(
                    """
                    update labs set published_at = published_at + interval '1 second'
                    where id = ?
                    """)
                .param(lab)
                .update())
        .isInstanceOf(DataAccessException.class);
    assertThatThrownBy(() ->
            jdbc.sql("update labs set published_by = ? where id = ?").params(otherTa, lab).update())
        .isInstanceOf(DataAccessException.class);
  }

  @Test
  void rejectsUnsureAndViolationWithoutEvidence() {
    assertThatThrownBy(() -> review("change", "unsure", "[]"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> review("change", "violation", "[]"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  private void review(String decision, String finalVerdict, String evidence) {
    jdbc.sql(
            """
            insert into finding_reviews
              (id, submission_id, constraint_code, reviewer_id, decision,
               proposed_verdict, final_verdict, evidence, reason)
            values (?, ?, 'C1', ?, ?, 'violation', ?, cast(? as jsonb), 'Reviewed')
            """)
        .params(UUID.randomUUID(), submission, ta, decision, finalVerdict, evidence)
        .update();
  }

  private String queueFlags() {
    return jdbc.sql(
            """
            select queued_for_review || '/' || sampled_for_review
            from findings where submission_id = ? and constraint_code = 'C1'
            """)
        .param(submission)
        .query(String.class)
        .single();
  }

  private UUID user(String role) {
    UUID id = UUID.randomUUID();
    jdbc.sql("insert into users (id, role) values (?, ?)").params(id, role).update();
    return id;
  }
}
