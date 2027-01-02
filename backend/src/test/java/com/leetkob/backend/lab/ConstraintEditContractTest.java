package com.leetkob.backend.lab;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** FAQ-07: what a TA may edit and when, as specified in docs/contract/constraint-edits.md. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ConstraintEditContractTest {

  private static final String PROBLEM = "urn:leetkob:problem:";

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;

  private UUID ta;
  private UUID student;
  private UUID lab;
  private UUID first;
  private UUID second;

  @BeforeEach
  void seed() {
    jdbc.sql("truncate submissions, labs, class_members, class_tas, classes, users cascade")
        .update();
    ta = user("TA");
    student = user("STUDENT");
    final UUID other = user("STUDENT");
    UUID classId = UUID.randomUUID();
    lab = UUID.randomUUID();
    jdbc.sql("insert into classes (id, name) values (?, 'Edits')").param(classId).update();
    jdbc.sql("insert into class_tas values (?, ?)").params(classId, ta).update();
    jdbc.sql("insert into class_members values (?, ?), (?, ?)")
        .params(classId, student, classId, other)
        .update();
    jdbc.sql(
            """
            insert into labs (id, class_id, title, opens_at, due_at)
            values (?, ?, 'Edits', now() - interval '2 days', now() - interval '1 hour')
            """)
        .params(lab, classId)
        .update();
    jdbc.sql("insert into lab_constraints values (?, 'C1', 1, 'No sort', 3), (?, 'C2', 2, 'x', 2)")
        .params(lab, lab)
        .update();
    first = submission(student);
    second = submission(other);
  }

  @Test
  void beforeTheLabOpensEverythingIsAllowed() throws Exception {
    opensIn("1 day");
    jdbc.sql("delete from submissions").update();
    call("POST", "", "{\"code\":\"C3\",\"text\":\" New \",\"deduction\":1.5}")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.code").value("C3"))
        .andExpect(jsonPath("$.text").value("New"));
    call("PUT", "/C1", "{\"text\":\"Other meaning\",\"deduction\":9}").andExpect(status().isOk());
    call("DELETE", "/C2", null).andExpect(status().isNoContent());
    assertThat(constraints()).containsExactly("C1|1|Other meaning|9.00", "C3|3|New|1.50");
    problem(
        call("POST", "", "{\"code\":\"C3\",\"text\":\"x\",\"deduction\":1}"),
        400,
        "invalid-request");
    edits("TA").andExpect(jsonPath("$.length()").value(3));
  }

  @Test
  void onceOpenNothingIsAddedOrRaised() throws Exception {
    problem(
        call("POST", "", "{\"code\":\"C3\",\"text\":\"New\",\"deduction\":1}"),
        409,
        "constraint-edit-not-allowed");
    problem(
        call("PUT", "/C1", "{\"text\":\"No sort\",\"deduction\":3.01}"),
        409,
        "constraint-edit-not-allowed");
    assertThat(constraints()).containsExactly("C1|1|No sort|3.00", "C2|2|x|2.00");
    assertThat(count("findings")).isEqualTo(4);
    assertThat(count("constraint_edits")).isZero();
  }

  @Test
  void changeCancelsItsFindingsAndChecksAgain() throws Exception {
    review(first, "C1");
    review(first, "C2");
    jdbc.sql("update labs set review_sampled_at = now()").update();

    call("PUT", "/C1", "{\"text\":\"Do not call `std::sort`.\",\"deduction\":2}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.deduction").value(2));

    assertThat(constraints()).containsExactly("C1|1|Do not call `std::sort`.|2.00", "C2|2|x|2.00");
    assertThat(codes("findings")).containsExactly("C2", "C2");
    assertThat(codes("finding_reviews")).containsExactly("C2");
    assertThat(codes("cancelled_findings")).containsExactly("C1", "C1");
    assertThat(codes("cancelled_finding_reviews")).containsExactly("C1");
    assertThat(openJobs()).isEqualTo(2);
    assertThat(sampled()).isFalse();
    // Publish waits for the new check.
    mvc.perform(request(HttpMethod.POST, "/labs/" + lab + "/review-sample").with(actor(ta, "TA")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value(PROBLEM + "review-not-ready"));
    mvc.perform(request(HttpMethod.POST, "/labs/" + lab + "/publish").with(actor(ta, "TA")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value(PROBLEM + "review-incomplete"));
  }

  @Test
  void lowerDeductionAloneAlsoCancels() throws Exception {
    call("PUT", "/C1", "{\"text\":\"No sort\",\"deduction\":1}").andExpect(status().isOk());
    assertThat(codes("findings")).containsExactly("C2", "C2");
    assertThat(openJobs()).isEqualTo(2);
  }

  @Test
  void sameValuesChangeNothing() throws Exception {
    call("PUT", "/C1", "{\"text\":\" No sort \",\"deduction\":3.0}").andExpect(status().isOk());
    assertThat(count("findings")).isEqualTo(4);
    assertThat(openJobs()).isZero();
    assertThat(count("constraint_edits")).isZero();
  }

  @Test
  void deletedConstraintLeavesTheQueueAndNeedsNoNewCheck() throws Exception {
    review(second, "C2");
    call("DELETE", "/C1", null).andExpect(status().isNoContent());
    assertThat(codes("findings")).containsExactly("C2", "C2");
    assertThat(openJobs()).isZero();
    review(first, "C2");
    mvc.perform(request(HttpMethod.POST, "/labs/" + lab + "/review-sample").with(actor(ta, "TA")))
        .andExpect(status().isOk());
    mvc.perform(request(HttpMethod.POST, "/labs/" + lab + "/publish").with(actor(ta, "TA")))
        .andExpect(status().isOk());
    // 10 minus C2 only.
    mvc.perform(
            request(HttpMethod.GET, "/labs/" + lab + "/submissions/" + first)
                .with(actor(student, "STUDENT")))
        .andExpect(jsonPath("$.score").value(8));
  }

  @Test
  void publishedLabIsClosed() throws Exception {
    jdbc.sql("update labs set published_at = now(), published_by = ?").param(ta).update();
    String body = "{\"text\":\"x\",\"deduction\":1}";
    problem(call("PUT", "/C1", body), 409, "lab-already-published");
    problem(call("DELETE", "/C1", null), 409, "lab-already-published");
    problem(
        call("POST", "", "{\"code\":\"C3\",\"text\":\"x\",\"deduction\":1}"),
        409,
        "lab-already-published");
  }

  @Test
  void studentsSeeTheEditsSinceTheOpening() throws Exception {
    opensIn("1 hour");
    call("PUT", "/C1", "{\"text\":\"Draft\",\"deduction\":3}").andExpect(status().isOk());
    opensIn("-1 second");
    jdbc.sql("update labs set opens_at = clock_timestamp()").update();
    mvc.perform(request(HttpMethod.GET, "/labs/" + lab).with(actor(student, "STUDENT")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.constraintsEditedAt").isEmpty());

    call("PUT", "/C1", "{\"text\":\"Clearer\",\"deduction\":1}").andExpect(status().isOk());
    edits("STUDENT")
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].code").value("C1"))
        .andExpect(jsonPath("$[0].action").value("change"))
        .andExpect(jsonPath("$[0].oldText").value("Draft"))
        .andExpect(jsonPath("$[0].newText").value("Clearer"))
        .andExpect(jsonPath("$[0].oldDeduction").value(3))
        .andExpect(jsonPath("$[0].newDeduction").value(1))
        .andExpect(jsonPath("$[0].editorName").doesNotExist());
    edits("TA")
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[1].editorName").value("Name"));
    mvc.perform(request(HttpMethod.GET, "/labs/" + lab).with(actor(student, "STUDENT")))
        .andExpect(jsonPath("$.constraintsEditedAt").isNotEmpty());
  }

  @Test
  void historyAndDecisionsStayAppendOnly() throws Exception {
    review(first, "C2");
    call("PUT", "/C1", "{\"text\":\"Clearer\",\"deduction\":1}").andExpect(status().isOk());
    for (String sql :
        List.of(
            "delete from constraint_edits",
            "update constraint_edits set new_text = 'x'",
            "delete from finding_reviews",
            "update finding_reviews set reason = 'x'")) {
      assertThrows(Exception.class, () -> jdbc.sql(sql).update(), sql);
    }
  }

  @Test
  void invalidBodiesAreRejected() throws Exception {
    for (String body :
        List.of(
            "{\"text\":\" \",\"deduction\":1}",
            "{\"text\":\"x\",\"deduction\":0}",
            "{\"text\":\"x\",\"deduction\":1.001}",
            "{\"text\":\"x\"}",
            "{\"code\":\"C9\",\"text\":\"x\",\"deduction\":1}",
            "[]")) {
      problem(call("PUT", "/C1", body), 400, "invalid-request");
    }
    problem(call("PUT", "/C7", "{\"text\":\"x\",\"deduction\":1}"), 404, "constraint-not-found");
    assertThat(count("constraint_edits")).isZero();
  }

  private ResultActions call(String method, String path, String body) throws Exception {
    var request =
        request(HttpMethod.valueOf(method), "/labs/" + lab + "/constraints" + path)
            .with(actor(ta, "TA"));
    if (body != null) {
      request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
    return mvc.perform(request);
  }

  private ResultActions edits(String role) throws Exception {
    return mvc.perform(
            request(HttpMethod.GET, "/labs/" + lab + "/constraint-edits")
                .with(actor(role.equals("TA") ? ta : student, role)))
        .andExpect(status().isOk());
  }

  private static void problem(ResultActions result, int status, String type) throws Exception {
    result.andExpect(status().is(status)).andExpect(jsonPath("$.type").value(PROBLEM + type));
  }

  private void review(UUID submission, String code) throws Exception {
    mvc.perform(
            request(
                    HttpMethod.PUT,
                    "/labs/" + lab + "/findings/" + submission + "/" + code + "/review")
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"decision\":\"accept\",\"finalVerdict\":\"violation\",\"reason\":\"Seen\","
                        + "\"evidence\":[{\"line\":1,\"text\":\"sort(a);\"}]}"))
        .andExpect(status().isOk());
  }

  private void opensIn(String interval) {
    jdbc.sql(
            "update labs set opens_at = now() + cast(? as interval),"
                + " due_at = now() + interval '2 days'")
        .param(interval)
        .update();
  }

  private List<String> constraints() {
    return jdbc.sql(
            "select code || '|' || ordinal || '|' || text || '|' || deduction"
                + " from lab_constraints order by ordinal")
        .query(String.class)
        .list();
  }

  private List<String> codes(String table) {
    return jdbc.sql("select constraint_code from " + table + " order by 1")
        .query(String.class)
        .list();
  }

  private int count(String table) {
    return jdbc.sql("select count(*) from " + table).query(Integer.class).single();
  }

  private int openJobs() {
    return jdbc.sql("select count(*) from check_jobs where finished_at is null")
        .query(Integer.class)
        .single();
  }

  private boolean sampled() {
    return jdbc.sql("select review_sampled_at is not null from labs").query(Boolean.class).single();
  }

  private UUID submission(UUID owner) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into submissions
              (id, lab_id, student_id, idempotency_key, code, size_bytes, submitted_at)
            values (?, ?, ?, ?, 'sort(a);', 8, now() - interval '3 hours')
            """)
        .params(id, lab, owner, id.toString())
        .update();
    jdbc.sql(
            """
            insert into judge_jobs (submission_id, enqueued_at, finished_at, result)
            values (?, now(), now(), '{"verdict":"AC","tests":[{"number":1,"verdict":"AC"}]}')
            """)
        .param(id)
        .update();
    jdbc.sql(
            "insert into check_jobs (submission_id, enqueued_at, finished_at)"
                + " values (?, now(), now())")
        .param(id)
        .update();
    jdbc.sql(
            """
            insert into findings (submission_id, constraint_code, verdict, source, evidence)
            values (?, 'C1', 'violation', 'hard_rule', '[{"line":1,"text":"sort(a);"}]'),
                   (?, 'C2', 'violation', 'hard_rule', '[{"line":1,"text":"sort(a);"}]')
            """)
        .params(id, id)
        .update();
    return id;
  }

  private UUID user(String role) {
    UUID id = UUID.randomUUID();
    jdbc.sql("insert into users (id, role, display_name) values (?, ?, 'Name')")
        .params(id, role)
        .update();
    return id;
  }

  private static org.springframework.test.web.servlet.request.RequestPostProcessor actor(
      UUID id, String role) {
    return jwt().jwt(token -> token.subject(id.toString()).claim("role", role));
  }
}
