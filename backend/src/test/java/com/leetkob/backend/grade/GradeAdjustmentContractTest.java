package com.leetkob.backend.grade;

import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** T107: explicit published corrections are auditable and visible to the owning student. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class GradeAdjustmentContractTest {

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;
  private UUID ta;
  private UUID outsider;
  private UUID student;
  private UUID other;
  private UUID lab;
  private UUID submission;

  @BeforeEach
  void seed() {
    jdbc.sql("truncate submissions, labs, class_members, class_tas, classes, users cascade")
        .update();
    ta = user("TA");
    outsider = user("TA");
    student = user("STUDENT");
    other = user("STUDENT");
    lab = UUID.randomUUID();
    submission = UUID.randomUUID();
    UUID classroom = UUID.randomUUID();
    jdbc.sql("insert into classes (id, name) values (?, 'Grades')").param(classroom).update();
    jdbc.sql("insert into class_tas values (?, ?)").params(classroom, ta).update();
    jdbc.sql("insert into class_members values (?, ?), (?, ?)")
        .params(classroom, student, classroom, other)
        .update();
    jdbc.sql(
            """
            insert into labs (id, class_id, title, opens_at, due_at)
            values (?, ?, 'Grades', now() - interval '2 days', now() - interval '1 day')
            """)
        .params(lab, classroom)
        .update();
    jdbc.sql("insert into lab_constraints values (?, 'C1', 1, 'No sort', 3)").param(lab).update();
    jdbc.sql(
            """
            with s as (
              insert into submissions
                (id, lab_id, student_id, idempotency_key, code, size_bytes, submitted_at)
              values (?, ?, ?, ?, 'sort(a);', 8, now() - interval '30 hours')
              returning id, submitted_at
            ) insert into judge_jobs (submission_id, enqueued_at, finished_at, result)
              select id, submitted_at, now(),
                '{"verdict":"AC","tests":[{"number":1,"verdict":"AC"}]}' from s
            """)
        .params(submission, lab, student, submission.toString())
        .update();
    jdbc.sql(
            """
            insert into findings (submission_id, constraint_code, verdict, source, evidence, reason)
            values (?, 'C1', 'violation', 'hard_rule', '[{"line":1,"text":"sort(a);"}]', 'Sort')
            """)
        .param(submission)
        .update();
  }

  @Test
  void correctionUpdatesBothStudentPathsAndPreservesPreviousScoreAndReason() throws Exception {
    publish();
    adjust(ta, submission.toString(), "8.5", " Corrected manually ")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.score").value(8.5))
        .andExpect(jsonPath("$.adjustments[0].previousScore").value(7))
        .andExpect(jsonPath("$.adjustments[0].reviewerId").value(ta.toString()))
        .andExpect(jsonPath("$.adjustments[0].reason").value("Corrected manually"))
        .andExpect(jsonPath("$.adjustments[0].adjustedAt").isNotEmpty());
    scores(8.5);
    mvc.perform(get(base()).with(actor(student, "STUDENT")))
        .andExpect(jsonPath("$.gradeAdjustment.reason").value("Corrected manually"));
    adjust(ta, submission.toString(), "0", "Zero correction")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.adjustments[0].previousScore").value(8.5))
        .andExpect(jsonPath("$.adjustments.length()").value(2));
    scores(0);
    assertThrows(
        Exception.class, () -> jdbc.sql("update grade_adjustments set score = 10").update());
    assertThrows(Exception.class, () -> jdbc.sql("delete from grade_adjustments").update());
  }

  @Test
  void refusesBeforePublicationAndDoesNotExposeCorrectionMetadata() throws Exception {
    adjust(ta, submission.toString(), "8", "No publish").andExpect(status().isConflict());
    mvc.perform(get("/labs/" + lab + "/grades").with(actor(ta, "TA")))
        .andExpect(status().isConflict());
    mvc.perform(get(base()).with(actor(student, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.gradeAdjustment").doesNotExist());
  }

  @Test
  void guardsRoleMembershipOwnershipAndCanonicalIds() throws Exception {
    publish();
    adjust(outsider, submission.toString(), "8", "Other class").andExpect(status().isNotFound());
    adjust(ta, UUID.randomUUID().toString(), "8", "Missing").andExpect(status().isNotFound());
    adjust(ta, "not-uuid", "8", "Invalid").andExpect(status().isBadRequest());
    mvc.perform(get("/labs/" + lab + "/grades").with(actor(student, "STUDENT")))
        .andExpect(status().isForbidden());
    mvc.perform(get("/labs/" + lab + "/grades").with(actor(student, "TA")))
        .andExpect(status().isUnauthorized());
    adjust(ta, submission.toString(), "8", "Visible to owner").andExpect(status().isOk());
    mvc.perform(get(base()).with(actor(other, "STUDENT"))).andExpect(status().isNotFound());
    mvc.perform(get("/student/labs").with(actor(other, "STUDENT")))
        .andExpect(jsonPath("$[0].score").doesNotExist());
  }

  @Test
  void rejectsInvalidPrecisionRangeOrReasonWithoutRounding() throws Exception {
    publish();
    for (String score : new String[] {"-0.01", "10.01", "8.001", "null"}) {
      adjust(ta, submission.toString(), score, "Invalid").andExpect(status().isBadRequest());
    }
    adjust(ta, submission.toString(), "8", " ").andExpect(status().isBadRequest());
    adjust(ta, submission.toString(), "8", "x".repeat(2001)).andExpect(status().isBadRequest());
    assertEquals(
        0, jdbc.sql("select count(*) from grade_adjustments").query(Integer.class).single());
    adjust(ta, submission.toString(), "10.00", "Full marks").andExpect(status().isOk());
    scores(10);
  }

  @Test
  void laterAppealAcceptancePreservesExplicitCorrectionAndTerminalAudit() throws Exception {
    publish();
    UUID appeal = UUID.randomUUID();
    jdbc.sql(
            """
            insert into deduction_appeals (id, submission_id, constraint_code, student_id, reason)
            values (?, ?, 'C1', ?, 'Review requested')
            """)
        .params(appeal, submission, student)
        .update();
    adjust(ta, submission.toString(), "8", "Explicit correction").andExpect(status().isOk());
    mvc.perform(
            post("/labs/" + lab + "/appeals/" + appeal + "/resolution")
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"accept\",\"reason\":\"Allowed\"}"))
        .andExpect(status().isOk());
    scores(8);
    mvc.perform(get(base()).with(actor(student, "STUDENT")))
        .andExpect(jsonPath("$.deductions.length()").value(0));
    adjust(ta, submission.toString(), "10", "Correction after accepted appeal")
        .andExpect(status().isOk());
    scores(10);
    assertEquals(
        1, jdbc.sql("select count(*) from appeal_resolutions").query(Integer.class).single());
  }

  @Test
  void eachAdjustmentCarriesTheNameOfItsReviewer() throws Exception {
    publish();
    adjust(ta, submission.toString(), "8", "No name yet")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.adjustments[0]").value(hasKey("reviewerName")))
        .andExpect(jsonPath("$.adjustments[0].reviewerName").value(nullValue()));
    jdbc.sql("update users set display_name = 'Trợ giảng A' where id = ?").param(ta).update();
    mvc.perform(get("/labs/" + lab + "/grades").with(actor(ta, "TA")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].adjustments[*].reviewerName").value("Trợ giảng A"));
  }

  private ResultActions adjust(UUID reviewer, String id, String score, String reason)
      throws Exception {
    String encoded = new tools.jackson.databind.json.JsonMapper().writeValueAsString(reason);
    return mvc.perform(
        post("/labs/" + lab + "/submissions/" + id + "/grade-adjustments")
            .with(actor(reviewer, "TA"))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"score\":" + score + ",\"reason\":" + encoded + "}"));
  }

  private void scores(double expected) throws Exception {
    mvc.perform(get(base()).with(actor(student, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.score").value(expected));
    mvc.perform(get("/student/labs").with(actor(student, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].score").value(expected));
  }

  private String base() {
    return "/labs/" + lab + "/submissions/" + submission;
  }

  private void publish() {
    jdbc.sql("update labs set published_at = now(), published_by = ? where id = ?")
        .params(ta, lab)
        .update();
  }

  private UUID user(String role) {
    UUID id = UUID.randomUUID();
    jdbc.sql("insert into users (id, role) values (?, ?)").params(id, role).update();
    return id;
  }

  private static RequestPostProcessor actor(UUID id, String role) {
    return jwt().jwt(token -> token.subject(id.toString()).claim("role", role));
  }
}
