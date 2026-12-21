package com.leetkob.backend.submission;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * The limit cause of each test (red team D-01b, D-02) reaches the student's status as {@code
 * tests[].cause} and the TA's review queue as {@code items[].limitCause}; results stored before the
 * field existed keep their old shape (docs/contract/get-student-judge-status.md,
 * docs/contract/get-review-queue.md).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LimitCauseContractTest {

  private static final String STATUS = "/labs/{lab}/submissions/{submission}";
  private static final String QUEUE = "/labs/{lab}/review-queue";

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;

  private UUID ta;
  private UUID alice;
  private UUID bob;
  private UUID lab;

  @BeforeEach
  void seed() {
    jdbc.sql(
            "truncate model_calls, submissions, labs, class_members, class_tas, classes, users"
                + " cascade")
        .update();
    ta = user("TA");
    alice = user("STUDENT");
    bob = user("STUDENT");
    UUID classId = UUID.randomUUID();
    jdbc.sql("insert into classes (id, name) values (?, 'Home')").params(classId).update();
    jdbc.sql("insert into class_tas values (?, ?)").params(classId, ta).update();
    jdbc.sql("insert into class_members values (?, ?), (?, ?)")
        .params(classId, alice, classId, bob)
        .update();
    lab = UUID.randomUUID();
    jdbc.sql(
            """
            insert into labs (id, class_id, title, opens_at, due_at)
            values (?, ?, 'Sum', now() - interval '2 days', now() - interval '1 hour')
            """)
        .params(lab, classId)
        .update();
  }

  @Test
  void studentSeesTheLimitBehindEachFailedTest() throws Exception {
    UUID submission = submission(alice);
    finish(
        submission,
        """
        {"verdict": "TLE", "tests": [
          {"number": 1, "verdict": "AC"},
          {"number": 2, "verdict": "TLE", "cause": "wall"},
          {"number": 3, "verdict": "RE", "cause": "output"},
          {"number": 4, "verdict": "TLE", "cause": "cpu"},
          {"number": 5, "verdict": "MLE", "cause": "memory"},
          {"number": 6, "verdict": "RE"}]}
        """);

    mvc.perform(get(STATUS, lab, submission).with(actor(alice, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.verdict").value("TLE"))
        .andExpect(jsonPath("$.tests[0].verdict").value("AC"))
        .andExpect(jsonPath("$.tests[0].cause").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.tests[1].cause").value("wall"))
        .andExpect(jsonPath("$.tests[2].verdict").value("RE"))
        .andExpect(jsonPath("$.tests[2].cause").value("output"))
        .andExpect(jsonPath("$.tests[3].cause").value("cpu"))
        .andExpect(jsonPath("$.tests[4].cause").value("memory"))
        .andExpect(jsonPath("$.tests[5].cause").doesNotHaveJsonPath());
  }

  @Test
  void resultWithoutCausesKeepsItsShapeForTheStudent() throws Exception {
    UUID submission = submission(bob);
    finish(submission, "{\"verdict\": \"RE\", \"tests\": [{\"number\": 1, \"verdict\": \"RE\"}]}");

    mvc.perform(get(STATUS, lab, submission).with(actor(bob, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.verdict").value("RE"))
        .andExpect(jsonPath("$.tests[0].verdict").value("RE"))
        .andExpect(jsonPath("$.tests[0].cause").doesNotHaveJsonPath());
  }

  @Test
  void taQueueNamesTheLimitOfTheFirstFailedTestOnly() throws Exception {
    finish(
        submission(alice),
        """
        {"verdict": "TLE", "tests": [
          {"number": 1, "verdict": "AC"},
          {"number": 2, "verdict": "TLE", "cause": "wall"},
          {"number": 3, "verdict": "RE", "cause": "output"}]}
        """);
    finish(
        submission(bob),
        "{\"verdict\": \"RE\", \"tests\": [{\"number\": 1, \"verdict\": \"RE\"}]}");

    mvc.perform(get(QUEUE, lab).with(actor(ta, "TA")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.items[?(@.student.id == '" + alice + "')].limitCause").value("wall"))
        .andExpect(jsonPath("$.items[?(@.student.id == '" + bob + "')].verdict").value("RE"))
        .andExpect(jsonPath("$.items[?(@.student.id == '" + bob + "')].limitCause").isEmpty());
  }

  private UUID user(String role) {
    UUID id = UUID.randomUUID();
    jdbc.sql("insert into users (id, role, display_name) values (?, ?, 'Someone')")
        .params(id, role)
        .update();
    return id;
  }

  private UUID submission(UUID student) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            with submitted as (
              insert into submissions
                (id, lab_id, student_id, idempotency_key, code, size_bytes, submitted_at)
              values (?, ?, ?, ?, 'int main() {}', 13, now() - interval '2 hours')
              returning id, submitted_at
            )
            insert into judge_jobs (submission_id, enqueued_at)
            select id, submitted_at from submitted
            """)
        .params(id, lab, student, id.toString())
        .update();
    return id;
  }

  private void finish(UUID id, String result) {
    jdbc.sql(
            """
            update judge_jobs set finished_at = now(), result = cast(? as jsonb)
            where submission_id = ?
            """)
        .params(result, id)
        .update();
  }

  private static RequestPostProcessor actor(UUID id, String role) {
    return jwt()
        .jwt(token ->
            token
                .subject(id.toString())
                .claim("role", role)
                .expiresAt(Instant.now().plusSeconds(60)));
  }
}
