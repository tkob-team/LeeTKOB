package com.leetkob.backend.submission;

import static org.assertj.core.api.Assertions.assertThat;

import com.leetkob.backend.TestcontainersConfiguration;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Verifies {@link CountedSubmissionSql} scopes counted submissions before {@code DISTINCT ON}. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class CountedSubmissionSqlTest {

  @Autowired private JdbcClient jdbc;

  private UUID classId;
  private UUID alice;
  private UUID bob;
  private UUID outsider;
  private UUID labOne;
  private UUID labTwo;

  @BeforeEach
  void seed() {
    jdbc.sql("truncate submissions, labs, class_members, classes, users cascade").update();
    classId = UUID.randomUUID();
    alice = user("alice@example.edu", "Alice");
    bob = user("bob@example.edu", "Bob");
    outsider = user("outsider@example.edu", "Outsider");
    jdbc.sql("insert into classes (id, name) values (?, 'Algorithms')").param(classId).update();
    jdbc.sql("insert into class_members (class_id, user_id) values (?, ?), (?, ?)")
        .params(classId, alice, classId, bob)
        .update();

    Instant opens = Instant.parse("2026-12-01T00:00:00Z");
    Instant due = Instant.parse("2026-12-10T00:00:00Z");
    labOne = lab(opens, due, "Lab 1");
    labTwo = lab(opens, due, "Lab 2");
  }

  @Test
  void forLabFiltersSubmissionsToRequestedLabOnly() {
    final UUID labOneEarly =
        submission(labOne, alice, Instant.parse("2026-12-02T10:00:00Z"), "key-1");
    final UUID labOneLatest =
        submission(labOne, alice, Instant.parse("2026-12-02T12:00:00Z"), "key-2");
    submission(labOne, alice, Instant.parse("2026-12-10T00:00:00Z"), "key-late");
    submission(labOne, outsider, Instant.parse("2026-12-02T11:00:00Z"), "key-outsider");
    final UUID labTwoSubmission =
        submission(labTwo, bob, Instant.parse("2026-12-03T10:00:00Z"), "key-3");

    List<UUID> ids =
        jdbc.sql(
                CountedSubmissionSql.withCountedSubmissionsForLab(
                    "select id from counted_submissions order by id"))
            .param("lab", labOne)
            .query(UUID.class)
            .list();

    assertThat(ids).containsExactly(labOneLatest);
    assertThat(ids).doesNotContain(labOneEarly, labTwoSubmission);
  }

  @Test
  void forLabAppliesLabFilterInsideDistinctOnPlan() {
    List<String> plan =
        jdbc.sql(
                "explain (costs off) "
                    + CountedSubmissionSql.withCountedSubmissionsForLab(
                        "select id from counted_submissions"))
            .param("lab", labOne)
            .query(String.class)
            .list();

    String joined = String.join("\n", plan);
    int uniqueIndex = joined.indexOf("Unique");
    int labFilterIndex = joined.indexOf("lab_id =");
    assertThat(uniqueIndex).isGreaterThanOrEqualTo(0);
    assertThat(labFilterIndex).isGreaterThan(uniqueIndex);
  }

  @Test
  void forStudentFiltersSubmissionsToRequestedStudentAcrossLabs() {
    submission(labOne, alice, Instant.parse("2026-12-02T10:00:00Z"), "k-a1-old");
    UUID aliceLabOne = submission(labOne, alice, Instant.parse("2026-12-02T11:00:00Z"), "k-a1-new");
    UUID aliceLabTwo = submission(labTwo, alice, Instant.parse("2026-12-03T09:00:00Z"), "k-a2");
    UUID bobLabOne = submission(labOne, bob, Instant.parse("2026-12-03T09:00:00Z"), "k-b1");

    List<UUID> ids =
        jdbc.sql(
                CountedSubmissionSql.withCountedSubmissionsForStudent(
                    "select id from counted_submissions order by lab_id, id"))
            .param("student", alice)
            .query(UUID.class)
            .list();

    assertThat(ids).containsExactlyInAnyOrder(aliceLabOne, aliceLabTwo);
    assertThat(ids).doesNotContain(bobLabOne);
  }

  private UUID user(String email, String displayName) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            "insert into users (id, email, display_name, role, password_hash)"
                + " values (?, ?, ?, 'STUDENT', 'hash')")
        .params(id, email, displayName)
        .update();
    return id;
  }

  private UUID lab(Instant opens, Instant due, String title) {
    UUID id = UUID.randomUUID();
    jdbc.sql("insert into labs (id, class_id, title, opens_at, due_at)" + " values (?, ?, ?, ?, ?)")
        .params(id, classId, title, Timestamp.from(opens), Timestamp.from(due))
        .update();
    return id;
  }

  private UUID submission(UUID labId, UUID studentId, Instant submittedAt, String key) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            "insert into submissions (id, lab_id, student_id, idempotency_key, code, size_bytes,"
                + " submitted_at) values (?, ?, ?, ?, 'int main(){}', 12, ?)")
        .params(id, labId, studentId, key, Timestamp.from(submittedAt))
        .update();
    return id;
  }
}
