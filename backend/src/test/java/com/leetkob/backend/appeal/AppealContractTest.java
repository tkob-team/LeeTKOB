package com.leetkob.backend.appeal;

import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
import tools.jackson.databind.json.JsonMapper;

/** T106: publication, ownership, deadline, immutable resolution and effective grades. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AppealContractTest {

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;
  @Autowired private JsonMapper json;

  private UUID student;
  private UUID other;
  private UUID ta;
  private UUID outsider;
  private UUID lab;
  private UUID submission;

  @BeforeEach
  void seed() {
    jdbc.sql("truncate submissions, labs, class_members, class_tas, classes, users cascade")
        .update();
    student = user("STUDENT");
    other = user("STUDENT");
    ta = user("TA");
    outsider = user("TA");
    UUID classroom = UUID.randomUUID();
    lab = UUID.randomUUID();
    submission = UUID.randomUUID();
    jdbc.sql("insert into classes (id, name) values (?, 'Appeals')").param(classroom).update();
    jdbc.sql("insert into class_members values (?, ?), (?, ?)")
        .params(classroom, student, classroom, other)
        .update();
    jdbc.sql("insert into class_tas values (?, ?)").params(classroom, ta).update();
    jdbc.sql(
            """
            insert into labs (id, class_id, title, opens_at, due_at)
            values (?, ?, 'Appeal lab', now() - interval '2 days', now() - interval '1 day')
            """)
        .params(lab, classroom)
        .update();
    jdbc.sql(
            """
            insert into lab_constraints
            values (?, 'C1', 1, 'No sort', 3), (?, 'C2', 2, 'No map', 2)
            """)
        .params(lab, lab)
        .update();
    jdbc.sql(
            """
            with s as (
              insert into submissions
                (id, lab_id, student_id, idempotency_key, code, size_bytes, submitted_at)
              values (?, ?, ?, ?, 'sort(a);', 8, now() - interval '30 hours')
              returning id, submitted_at
            ) insert into judge_jobs (submission_id, enqueued_at, finished_at, result)
              select id, submitted_at, now(), '{"verdict":"AC","tests":[{"number":1,"verdict":"AC"}]}' from s
            """)
        .params(submission, lab, student, submission.toString())
        .update();
    jdbc.sql(
            """
            insert into findings (submission_id, constraint_code, verdict, source, evidence, reason)
            values (?, 'C1', 'violation', 'hard_rule', '[{"line":1,"text":"sort(a);"}]', 'Sort'),
                   (?, 'C2', 'violation', 'hard_rule', '[{"line":1,"text":"map"}]', 'Map')
            """)
        .params(submission, submission)
        .update();
  }

  @Test
  void beforePublishExposesNoAppealOrFinding() throws Exception {
    create(student, "C1", "Disagree")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:lab-not-published"));
    mvc.perform(get(base() + "/appeals").with(actor(student, "STUDENT")))
        .andExpect(status().isConflict());
    assertEquals(0, count("deduction_appeals"));
  }

  @Test
  void ownershipRolesClassAndStaleClaimsAreEnforced() throws Exception {
    publish("now()");
    create(other, "C1", "Disagree").andExpect(status().isNotFound());
    mvc.perform(get(base() + "/appeals").with(actor(other, "STUDENT")))
        .andExpect(status().isNotFound());
    mvc.perform(get("/labs/" + lab + "/appeals").with(actor(outsider, "TA")))
        .andExpect(status().isNotFound());
    mvc.perform(get("/labs/" + lab + "/appeals").with(actor(student, "STUDENT")))
        .andExpect(status().isForbidden());
    mvc.perform(get(base() + "/appeals").with(actor(student, "TA")))
        .andExpect(status().isUnauthorized());
    mvc.perform(get(base() + "/appeals")).andExpect(status().isUnauthorized());
    mvc.perform(get("/labs/not-uuid/appeals").with(actor(ta, "TA")))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/labs/" + UUID.randomUUID() + "/appeals").with(actor(ta, "TA")))
        .andExpect(status().isNotFound());
  }

  @Test
  void acceptedAppealRemovesOnlyItsDeductionAndCannotBeReopened() throws Exception {
    publish("now()");
    scores(5);
    String id = appeal("C1");
    resolve(id, ta, "accept", "Allowed call")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("accepted"))
        .andExpect(jsonPath("$.reviewerId").value(ta.toString()))
        .andExpect(jsonPath("$.resolutionReason").value("Allowed call"))
        .andExpect(jsonPath("$.resolvedAt").isNotEmpty());
    scores(8);
    mvc.perform(get(base()).with(actor(student, "STUDENT")))
        .andExpect(jsonPath("$.deductions.length()").value(1))
        .andExpect(jsonPath("$.deductions[0].code").value("C2"));
    resolve(id, ta, "reject", "Reopen").andExpect(status().isConflict());
    create(student, "C1", "Again").andExpect(status().isConflict());
    assertEquals(1, count("deduction_appeals"));
    assertEquals(1, count("appeal_resolutions"));
    assertEquals(2, count("findings"));
    assertThrows(
        Exception.class, () -> jdbc.sql("update deduction_appeals set reason = 'edit'").update());
    assertThrows(Exception.class, () -> jdbc.sql("delete from appeal_resolutions").update());
  }

  @Test
  void rejectionKeepsGradeAndReasonIsMandatoryForBothActions() throws Exception {
    publish("now()");
    create(student, "C1", " ").andExpect(status().isBadRequest());
    create(student, "C1", "x".repeat(2001)).andExpect(status().isBadRequest());
    create(student, "C1", "bad\u0000text").andExpect(status().isBadRequest());
    String id = appeal("C1");
    resolve(id, ta, "reject", " ").andExpect(status().isBadRequest());
    resolve(id, ta, "reopen", "No").andExpect(status().isBadRequest());
    resolve(id, outsider, "accept", "No").andExpect(status().isNotFound());
    resolve(UUID.randomUUID().toString(), ta, "accept", "No").andExpect(status().isNotFound());
    resolve(id, ta, "reject", " Still a violation ")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("rejected"))
        .andExpect(jsonPath("$.resolutionReason").value("Still a violation"));
    scores(5);
  }

  @Test
  void sevenDayWindowClosesButResolutionAndReadingRemainAvailable() throws Exception {
    publish("now() - interval '7 days'");
    create(student, "C1", "Too late")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:appeal-window-closed"));
    mvc.perform(get(base() + "/appeals").with(actor(student, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store"));
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into deduction_appeals (id, submission_id, constraint_code, student_id, reason)
            values (?, ?, 'C1', ?, 'Created in window')
            """)
        .params(id, submission, student)
        .update();
    resolve(id.toString(), ta, "accept", "Reviewed late").andExpect(status().isOk());
  }

  @Test
  void passMissingAndNonAcFindingsCannotBeAppealed() throws Exception {
    publish("now() - interval '6 days 23 hours'");
    create(student, "C9", "Absent").andExpect(status().isNotFound());
    jdbc.sql("update findings set verdict = 'pass' where constraint_code = 'C1'").update();
    create(student, "C1", "Pass").andExpect(status().isNotFound());
    jdbc.sql("update judge_jobs set result = '{\"verdict\":\"WA\",\"tests\":[]}'::jsonb").update();
    create(student, "C2", "Non AC").andExpect(status().isNotFound());
  }

  @Test
  void reviewerNameIsTheDisplayNameOfTheReviewerAndNullWhilePending() throws Exception {
    jdbc.sql("update users set display_name = 'Trợ giảng An' where id = ?").param(ta).update();
    publish("now()");
    String accepted = appeal("C1");
    String rejected = appeal("C2");
    for (String path : List.of("/labs/" + lab + "/appeals", base() + "/appeals")) {
      boolean student = path.startsWith(base());
      mvc.perform(get(path).with(student ? actor(this.student, "STUDENT") : actor(ta, "TA")))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$[0].status").value("pending"))
          .andExpect(jsonPath("$[0]", hasKey("reviewerName")))
          .andExpect(jsonPath("$[0].reviewerName").value(nullValue()))
          .andExpect(jsonPath("$[0].reviewerId").value(nullValue()));
    }
    resolve(accepted, ta, "accept", "Allowed call")
        .andExpect(jsonPath("$.status").value("accepted"))
        .andExpect(jsonPath("$.reviewerId").value(ta.toString()))
        .andExpect(jsonPath("$.reviewerName").value("Trợ giảng An"));
    resolve(rejected, ta, "reject", "Still a violation")
        .andExpect(jsonPath("$.status").value("rejected"))
        .andExpect(jsonPath("$.reviewerId").value(ta.toString()))
        .andExpect(jsonPath("$.reviewerName").value("Trợ giảng An"));
    mvc.perform(get("/labs/" + lab + "/appeals").with(actor(ta, "TA")))
        .andExpect(jsonPath("$[0].reviewerName").value("Trợ giảng An"))
        .andExpect(jsonPath("$[1].reviewerName").value("Trợ giảng An"));
  }

  @Test
  void reviewerWithoutDisplayNameHasOnlyAnId() throws Exception {
    publish("now()");
    resolve(appeal("C1"), ta, "accept", "Allowed call")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.reviewerId").value(ta.toString()))
        .andExpect(jsonPath("$", hasKey("reviewerName")))
        .andExpect(jsonPath("$.reviewerName").value(nullValue()));
  }

  private void publish(String time) {
    jdbc.sql("update labs set published_at = " + time + ", published_by = ? where id = ?")
        .params(ta, lab)
        .update();
  }

  @Test
  void concurrentCreationAndResolutionEachHaveOneWinner() throws Exception {
    publish("now() - interval '6 days 23 hours'");
    List<Integer> creation =
        race(() -> create(student, "C1", "Concurrent").andReturn().getResponse().getStatus());
    assertEquals(List.of(201, 409), creation);
    String id = jdbc.sql("select id from deduction_appeals").query(UUID.class).single().toString();
    List<Integer> resolution =
        race(() ->
            resolve(id, ta, "accept", "Concurrent decision").andReturn().getResponse().getStatus());
    assertEquals(List.of(200, 409), resolution);
    assertEquals(1, count("deduction_appeals"));
    assertEquals(1, count("appeal_resolutions"));
    scores(8);
  }

  private static List<Integer> race(Callable<Integer> operation) throws Exception {
    CountDownLatch ready = new CountDownLatch(2);
    CountDownLatch start = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      Callable<Integer> call =
          () -> {
            ready.countDown();
            if (!start.await(10, TimeUnit.SECONDS)) {
              throw new IllegalStateException("Race did not start");
            }
            return operation.call();
          };
      var first = executor.submit(call);
      var second = executor.submit(call);
      if (!ready.await(10, TimeUnit.SECONDS)) {
        throw new IllegalStateException("Workers did not start");
      }
      start.countDown();
      return java.util.stream.Stream.of(
              first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS))
          .sorted()
          .toList();
    }
  }

  private String appeal(String code) throws Exception {
    String response =
        create(student, code, " Please review ")
            .andExpect(status().isCreated())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.reason").value("Please review"))
            .andExpect(jsonPath("$.studentId").value(student.toString()))
            .andExpect(jsonPath("$.createdAt").isNotEmpty())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return json.readTree(response).get("id").asText();
  }

  private void scores(int expected) throws Exception {
    mvc.perform(get(base()).with(actor(student, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.score").value(expected));
    mvc.perform(get("/student/labs").with(actor(student, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].score").value(expected));
  }

  private ResultActions create(UUID actor, String code, String reason) throws Exception {
    return mvc.perform(
        post(base() + "/appeals/" + code)
            .with(actor(actor, "STUDENT"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("reason", reason))));
  }

  private ResultActions resolve(String id, UUID reviewer, String decision, String reason)
      throws Exception {
    return mvc.perform(
        post("/labs/" + lab + "/appeals/" + id + "/resolution")
            .with(actor(reviewer, "TA"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("decision", decision, "reason", reason))));
  }

  private String base() {
    return "/labs/" + lab + "/submissions/" + submission;
  }

  private int count(String table) {
    return jdbc.sql("select count(*) from " + table).query(Integer.class).single();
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
