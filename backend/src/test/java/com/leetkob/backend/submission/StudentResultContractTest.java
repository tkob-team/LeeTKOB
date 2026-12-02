package com.leetkob.backend.submission;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Student-facing results and privacy before and after publication (docs/contract/human-gate.md).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class StudentResultContractTest {

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;

  private UUID ta;
  private UUID student;
  private UUID peer;
  private UUID lab;
  private UUID earlier;
  private UUID counted;

  @BeforeEach
  void seed() {
    jdbc.sql("truncate submissions, labs, class_members, class_tas, classes, users cascade")
        .update();
    ta = user("TA");
    student = user("STUDENT");
    peer = user("STUDENT");
    UUID classId = UUID.randomUUID();
    lab = UUID.randomUUID();
    jdbc.sql("insert into classes (id, name) values (?, 'Results')").param(classId).update();
    jdbc.sql("insert into class_tas values (?, ?)").params(classId, ta).update();
    jdbc.sql("insert into class_members values (?, ?), (?, ?)")
        .params(classId, student, classId, peer)
        .update();
    jdbc.sql(
            """
            insert into labs (id, class_id, title, opens_at, due_at, review_sample_seed)
            values (?, ?, 'Lab 1', now() - interval '2 days', now() - interval '1 hour', 42001)
            """)
        .params(lab, classId)
        .update();
    jdbc.sql(
            """
            insert into lab_constraints (lab_id, code, ordinal, text, deduction)
            values (?, 'C1', 1, 'No library sort', 3),
                   (?, 'C2', 2, 'Manual merge sort', 4),
                   (?, 'C3', 3, 'No globals', 2)
            """)
        .params(lab, lab, lab)
        .update();
    earlier = submission(student, 7200);
    counted = submission(student, 5400);
    finish(earlier, "AC");
    finish(counted, "AC");
  }

  @Test
  void beforePublishStudentSeesNoFindingsDeductionsOrScore() throws Exception {
    finding(counted, "C1", "violation", "[{\"line\":1,\"text\":\"sort(a);\"}]", null);
    finding(counted, "C2", "unsure", "[]", "timeout");
    finding(counted, "C3", "pass", "[]", null);
    jdbc.sql(
            "update findings set queued_for_review = true, sampled_for_review = true"
                + " where submission_id = ? and constraint_code = 'C3'")
        .param(counted)
        .update();

    mvc.perform(get("/student/labs").with(actor(student, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].published").value(false))
        .andExpect(jsonPath("$[0].score").doesNotHaveJsonPath());

    mvc.perform(
            get("/labs/{lab}/submissions/{submission}", lab, counted)
                .with(actor(student, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.counted").value(true))
        .andExpect(jsonPath("$.verdict").value("AC"))
        .andExpect(jsonPath("$.publishedAt").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.score").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.deductions").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.findings").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.sampledForReview").doesNotHaveJsonPath());
  }

  @Test
  void afterPublishOwnerSeesFinalScoreAndLatestViolationDeductionsOnly() throws Exception {
    finding(counted, "C1", "violation", "[{\"line\":1,\"text\":\"sort(a);\"}]", null);
    finding(counted, "C2", "unsure", "[]", "timeout");
    finding(counted, "C3", "pass", "[]", null);
    jdbc.sql(
            "update findings set queued_for_review = true, sampled_for_review = true"
                + " where submission_id = ? and constraint_code = 'C3'")
        .param(counted)
        .update();

    review(counted, "C1", "reject", "violation", "pass", "[]", "False positive", 300);
    review(counted, "C2", "change", "unsure", "pass", "[]", "First pass", 200);
    review(
        counted,
        "C2",
        "change",
        "unsure",
        "violation",
        "[{\"line\":5,\"text\":\"bubble();\"}]",
        "Latest violation",
        100);
    review(
        counted,
        "C3",
        "reject",
        "pass",
        "violation",
        "[{\"line\":2,\"text\":\"int g;\"}]",
        "Global variable found",
        50);
    publish();

    mvc.perform(get("/student/labs").with(actor(student, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].published").value(true))
        .andExpect(jsonPath("$[0].score").value(4.0));

    mvc.perform(
            get("/labs/{lab}/submissions/{submission}", lab, counted)
                .with(actor(student, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.publishedAt").isString())
        .andExpect(jsonPath("$.score").value(4.0))
        .andExpect(jsonPath("$.deductions.length()").value(2))
        .andExpect(jsonPath("$.deductions[0].code").value("C2"))
        .andExpect(jsonPath("$.deductions[0].deduction").value(4.0))
        .andExpect(jsonPath("$.deductions[0].evidence[0].line").value(5))
        .andExpect(jsonPath("$.deductions[0].reason").value("Latest violation"))
        .andExpect(jsonPath("$.deductions[0].reviewerId").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.deductions[0].decision").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.deductions[0].proposedVerdict").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.deductions[1].code").value("C3"))
        .andExpect(jsonPath("$.deductions[1].deduction").value(2.0));

    mvc.perform(
            get("/labs/{lab}/submissions/{submission}", lab, earlier)
                .with(actor(student, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.counted").value(false))
        .andExpect(jsonPath("$.publishedAt").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.score").doesNotHaveJsonPath())
        .andExpect(jsonPath("$.deductions").doesNotHaveJsonPath());
  }

  @Test
  void unqueuedFindingsUseTheLatestTaDecisionInBothStudentScorePaths() throws Exception {
    finding(counted, "C1", "pass", "[]", null);
    finding(counted, "C2", "pass", "[]", null);

    review(
        counted,
        "C1",
        "change",
        "pass",
        "violation",
        "[{\"line\":1,\"text\":\"sort(a);\"}]",
        "Missed violation",
        300);
    review(
        counted,
        "C2",
        "change",
        "pass",
        "violation",
        "[{\"line\":2,\"text\":\"int g;\"}]",
        "First decision",
        200);
    review(counted, "C2", "change", "violation", "pass", "[]", "Corrected decision", 100);
    publish();

    mvc.perform(get("/student/labs").with(actor(student, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].score").value(7.0));

    mvc.perform(
            get("/labs/{lab}/submissions/{submission}", lab, counted)
                .with(actor(student, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.score").value(7.0))
        .andExpect(jsonPath("$.deductions.length()").value(1))
        .andExpect(jsonPath("$.deductions[0].code").value("C1"))
        .andExpect(jsonPath("$.deductions[0].reason").value("Missed violation"));
  }

  @Test
  void totalDeductionOverTenClampsToZeroAndOtherStudentIsDenied() throws Exception {
    jdbc.sql("insert into lab_constraints values (?, 'C4', 4, 'Extra', 6)").param(lab).update();
    finding(counted, "C1", "violation", "[{\"line\":1,\"text\":\"sort(a);\"}]", null);
    finding(counted, "C2", "violation", "[{\"line\":2,\"text\":\"x;\"}]", null);
    finding(counted, "C4", "violation", "[{\"line\":3,\"text\":\"y;\"}]", null);
    review(
        counted,
        "C1",
        "accept",
        "violation",
        "violation",
        "[{\"line\":1,\"text\":\"sort(a);\"}]",
        "R1",
        30);
    review(
        counted,
        "C2",
        "accept",
        "violation",
        "violation",
        "[{\"line\":2,\"text\":\"x;\"}]",
        "R2",
        20);
    review(
        counted,
        "C4",
        "accept",
        "violation",
        "violation",
        "[{\"line\":3,\"text\":\"y;\"}]",
        "R4",
        10);
    publish();

    mvc.perform(
            get("/labs/{lab}/submissions/{submission}", lab, counted)
                .with(actor(student, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.score").value(0));

    mvc.perform(
            get("/labs/{lab}/submissions/{submission}", lab, counted).with(actor(peer, "STUDENT")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:submission-not-found"));
  }

  @Test
  void nonAcCountedSubmissionGetsZeroAndNoDeductions() throws Exception {
    UUID waCounted = submission(peer, 5000);
    finish(waCounted, "WA");
    publish();

    mvc.perform(
            get("/labs/{lab}/submissions/{submission}", lab, waCounted)
                .with(actor(peer, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.counted").value(true))
        .andExpect(jsonPath("$.verdict").value("WA"))
        .andExpect(jsonPath("$.publishedAt").isString())
        .andExpect(jsonPath("$.score").value(0))
        .andExpect(jsonPath("$.deductions").isEmpty());
  }

  private UUID user(String role) {
    UUID id = UUID.randomUUID();
    jdbc.sql("insert into users (id, role) values (?, ?)").params(id, role).update();
    return id;
  }

  private UUID submission(UUID owner, int secondsAgo) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            with submitted as (
              insert into submissions
                (id, lab_id, student_id, idempotency_key, code, size_bytes, submitted_at)
              values (?, ?, ?, ?, 'int main() {}', 13, now() - ? * interval '1 second')
              returning id, submitted_at
            )
            insert into judge_jobs (submission_id, enqueued_at)
            select id, submitted_at from submitted
            """)
        .params(id, lab, owner, id.toString(), secondsAgo)
        .update();
    return id;
  }

  private void finish(UUID id, String verdict) {
    jdbc.sql(
            """
            update judge_jobs set finished_at = now(), result = jsonb_build_object(
              'verdict', cast(? as text), 'tests', jsonb_build_array(
                jsonb_build_object('number', 1, 'verdict', cast(? as text))))
            where submission_id = ?
            """)
        .params(verdict, verdict, id)
        .update();
  }

  private void finding(
      UUID submissionId, String code, String verdict, String evidence, String cause) {
    jdbc.sql(
            """
            insert into findings
              (submission_id, constraint_code, verdict, source, evidence, reason, unsure_cause)
            values (?, ?, ?, 'hard_rule', cast(? as jsonb), 'checker reason', ?)
            """)
        .params(submissionId, code, verdict, evidence, cause)
        .update();
  }

  private void review(
      UUID submissionId,
      String code,
      String decision,
      String proposed,
      String finalVerdict,
      String evidence,
      String reason,
      int secondsAgo) {
    jdbc.sql(
            """
            insert into finding_reviews
              (id, submission_id, constraint_code, reviewer_id, decision, proposed_verdict,
               final_verdict, evidence, reason, reviewed_at)
            values (?, ?, ?, ?, ?, ?, ?, cast(? as jsonb), ?, now() - ? * interval '1 second')
            """)
        .params(
            UUID.randomUUID(),
            submissionId,
            code,
            ta,
            decision,
            proposed,
            finalVerdict,
            evidence,
            reason,
            secondsAgo)
        .update();
  }

  private void publish() {
    jdbc.sql(
            "update labs set review_sampled_at = now(), published_at = now(), published_by = ?"
                + " where id = ?")
        .params(ta, lab)
        .update();
  }

  private static RequestPostProcessor actor(UUID id, String role) {
    return jwt().jwt(token -> token.subject(id.toString()).claim("role", role));
  }
}
