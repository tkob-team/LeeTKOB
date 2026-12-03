package com.leetkob.backend.review;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
import tools.jackson.databind.json.JsonMapper;

/** A review decision has a bounded size (docs/contract/human-gate.md, review decision limits). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ReviewDecisionSizeContractTest {

  private static final String PATH = "/labs/{lab}/findings/{submission}/C1/review";

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;
  @Autowired private JsonMapper json;

  private UUID ta;
  private UUID lab;
  private UUID submission;

  @BeforeEach
  void seed() {
    jdbc.sql("truncate submissions, labs, class_members, class_tas, classes, users cascade")
        .update();
    ta = user("TA");
    UUID student = user("STUDENT");
    UUID classId = UUID.randomUUID();
    lab = UUID.randomUUID();
    submission = UUID.randomUUID();
    jdbc.sql("insert into classes (id, name) values (?, 'Gate')").param(classId).update();
    jdbc.sql("insert into class_tas values (?, ?)").params(classId, ta).update();
    jdbc.sql("insert into class_members values (?, ?)").params(classId, student).update();
    jdbc.sql(
            """
            insert into labs (id, class_id, opens_at, due_at, review_sample_seed)
            values (?, ?, now() - interval '2 days', now() - interval '1 day', 42001)
            """)
        .params(lab, classId)
        .update();
    jdbc.sql("insert into lab_constraints values (?, 'C1', 1, 'No sort', 3)").param(lab).update();
    jdbc.sql(
            """
            with created as (
              insert into submissions
                (id, lab_id, student_id, idempotency_key, code, size_bytes, submitted_at)
              values (?, ?, ?, ?, 'sort(a);', 8, now() - interval '30 hours')
              returning id, submitted_at
            )
            insert into judge_jobs (submission_id, enqueued_at, finished_at, result)
            select id, submitted_at, now(), '{"verdict":"AC","tests":[]}' from created
            """)
        .params(submission, lab, student, submission.toString())
        .update();
    jdbc.sql(
            """
            insert into findings
              (submission_id, constraint_code, verdict, source, evidence, reason, unsure_cause)
            values (?, 'C1', 'unsure', 'guardrail', '[]'::jsonb, 'checker reason', 'timeout')
            """)
        .param(submission)
        .update();
  }

  @Test
  void aReasonOfTwoThousandCharactersIsAcceptedAndOneMoreIsNot() throws Exception {
    decide("x".repeat(2000), List.of(evidence("sort(a);"))).andExpect(status().isOk());
    invalid(decide("x".repeat(2001), List.of(evidence("sort(a);"))));
  }

  @Test
  void aHugeReasonIsRejected() throws Exception {
    invalid(decide("x".repeat(1_000_000), List.of(evidence("sort(a);"))));
  }

  @Test
  void twentyEvidenceLinesAreAcceptedAndTwentyOneAreNot() throws Exception {
    decide("Reviewed", lines(20)).andExpect(status().isOk());
    invalid(decide("Reviewed", lines(21)));
  }

  @Test
  void manyEvidenceLinesAreRejected() throws Exception {
    invalid(decide("Reviewed", lines(200_000)));
  }

  @Test
  void anEvidenceTextOfTwoThousandCharactersIsAcceptedAndOneMoreIsNot() throws Exception {
    decide("Reviewed", List.of(evidence("y".repeat(2000)))).andExpect(status().isOk());
    invalid(decide("Reviewed", List.of(evidence("y".repeat(2001)))));
    invalid(decide("Reviewed", List.of(evidence("y".repeat(3_000_000)))));
  }

  private void invalid(ResultActions result) throws Exception {
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:invalid-request"));
  }

  private ResultActions decide(String reason, List<Map<String, Object>> evidence) throws Exception {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("decision", "change");
    body.put("finalVerdict", "violation");
    body.put("evidence", evidence);
    body.put("reason", reason);
    return mvc.perform(
        put(PATH, lab, submission)
            .with(actor(ta, "TA"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body)));
  }

  private static Map<String, Object> evidence(String text) {
    return Map.of("line", 1, "text", text);
  }

  private static List<Map<String, Object>> lines(int count) {
    List<Map<String, Object>> items = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      items.add(evidence("sort(a);"));
    }
    return items;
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
