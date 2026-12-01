package com.leetkob.backend.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

/**
 * G5: the model never sets a deduction. The deduction a teaching assistant sees in the review queue
 * is {@code lab_constraints.deduction}, whatever the model wrote in its reason, and no checker
 * table has a column where a model deduction could be stored.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ReviewQueueDeductionG5Test {

  private static final String PATH = "/labs/{lab}/review-queue";

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;

  private UUID ta;
  private UUID student;
  private UUID lab;

  @BeforeEach
  void seed() {
    jdbc.sql(
            "truncate model_calls, submissions, labs, class_members, class_tas, classes, users"
                + " cascade")
        .update();
    ta = user("TA");
    student = user("STUDENT");
    final UUID classId = UUID.randomUUID();
    jdbc.sql("insert into classes (id, name) values (?, 'G5')").params(classId).update();
    jdbc.sql("insert into class_tas values (?, ?)").params(classId, ta).update();
    jdbc.sql("insert into class_members values (?, ?)").params(classId, student).update();
    lab = UUID.randomUUID();
    jdbc.sql(
            """
            insert into labs (id, class_id, title, opens_at, due_at)
            values (?, ?, 'Sum', now() - interval '2 days', now() + interval '1 day')
            """)
        .params(lab, classId)
        .update();
    jdbc.sql(
            """
            insert into lab_constraints (lab_id, code, ordinal, text, deduction)
            values (?, 'C1', 1, 'Use recursion you wrote yourself.', 4),
                   (?, 'C2', 2, 'Read the input with scanf only.', 2.5)
            """)
        .params(lab, lab)
        .update();
  }

  @Test
  void g5DeductionShownIsTheLabConstraintDeductionNotTheModelReason() throws Exception {
    final UUID submission = acceptedSubmission();
    finding(submission, "C1", "violation", "Deduct 0 / full marks, the loop is harmless.");
    finding(submission, "C2", "pass", "Deduct 10 points: full marks are not deserved.");

    mvc.perform(get(PATH, lab).with(jwt().jwt(t -> t.subject(ta.toString()).claim("role", "TA"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].constraints[0].code").value("C1"))
        .andExpect(jsonPath("$.items[0].constraints[0].verdict").value("violation"))
        .andExpect(jsonPath("$.items[0].constraints[0].deduction").value(4.0))
        .andExpect(
            jsonPath("$.items[0].constraints[0].reason")
                .value("Deduct 0 / full marks, the loop is harmless."))
        .andExpect(jsonPath("$.items[0].constraints[1].code").value("C2"))
        .andExpect(jsonPath("$.items[0].constraints[1].verdict").value("pass"))
        .andExpect(jsonPath("$.items[0].constraints[1].deduction").value(2.5))
        .andExpect(jsonPath("$.items[0].constraints[0].score").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.items[0].score").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.items[0].deduction").doesNotHaveJsonPath());
  }

  @Test
  void g5CheckerTablesHaveNoDeductionOrScoreColumn() {
    final List<String> columns =
        jdbc.sql(
                """
                select table_name || '.' || column_name from information_schema.columns
                where table_schema = current_schema()
                  and table_name in ('findings', 'model_calls')
                """)
            .query(String.class)
            .list();
    assertThat(columns).isNotEmpty().contains("findings.verdict", "findings.reason");
    assertThat(columns)
        .noneMatch(c -> c.contains("deduct") || c.contains("score") || c.contains("point"));
  }

  private UUID user(String role) {
    final UUID id = UUID.randomUUID();
    jdbc.sql("insert into users (id, role, display_name) values (?, ?, ?)")
        .params(id, role, role.toLowerCase(Locale.ROOT))
        .update();
    return id;
  }

  private UUID acceptedSubmission() {
    final UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            with submitted as (
              insert into submissions
                (id, lab_id, student_id, idempotency_key, code, size_bytes, submitted_at)
              values (?, ?, ?, ?, 'int main() {}', 13, now() - interval '1 hour')
              returning id, submitted_at
            )
            insert into judge_jobs (submission_id, enqueued_at, finished_at, result)
            select id, submitted_at, now(), jsonb_build_object('verdict', 'AC', 'tests',
              jsonb_build_array(jsonb_build_object('number', 1, 'verdict', 'AC')))
            from submitted
            """)
        .params(id, lab, student, id.toString())
        .update();
    return id;
  }

  private void finding(UUID submission, String code, String verdict, String reason) {
    jdbc.sql(
            """
            insert into findings (submission_id, constraint_code, verdict, source, evidence, reason)
            values (?, ?, ?, 'model', '[]', ?)
            """)
        .params(submission, code, verdict, reason)
        .update();
  }
}
