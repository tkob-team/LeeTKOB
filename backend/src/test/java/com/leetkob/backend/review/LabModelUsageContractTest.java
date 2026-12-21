package com.leetkob.backend.review;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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

/** {@code GET /labs/{labId}/model-usage}, as specified in docs/contract/get-lab-model-usage.md. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LabModelUsageContractTest {

  private static final String PATH = "/labs/{lab}/model-usage";

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;

  private UUID ta;
  private UUID otherTa;
  private UUID student;
  private UUID lab;
  private UUID otherLab;

  @BeforeEach
  void seed() {
    jdbc.sql(
            "truncate model_calls, checker_model_attempts, submissions, labs, class_members,"
                + " class_tas, classes, users cascade")
        .update();
    ta = user("TA");
    otherTa = user("TA");
    student = user("STUDENT");
    UUID classId = UUID.randomUUID();
    UUID otherClass = UUID.randomUUID();
    jdbc.sql("insert into classes (id, name) values (?, 'Home'), (?, 'Other')")
        .params(classId, otherClass)
        .update();
    jdbc.sql("insert into class_tas values (?, ?), (?, ?)")
        .params(classId, ta, otherClass, otherTa)
        .update();
    lab = lab(classId);
    otherLab = lab(otherClass);
  }

  @Test
  void taOfTheClassReadsCallsAndCostOfTheLabOnly() throws Exception {
    final UUID first = submission(lab);
    final UUID second = submission(lab);
    submission(lab); // judged without the model
    final UUID elsewhere = submission(otherLab);
    modelCall(first, "0.000400");
    modelCall(first, "0.000300");
    modelCall(second, "0.000200");
    modelCall(elsewhere, "0.500000");
    attempt(first, 1, "0.000400");
    attempt(first, 2, "0.000300");
    attempt(second, 1, null); // price unknown
    attempt(elsewhere, 1, "0.500000");

    mvc.perform(get(PATH, lab).with(actor(ta, "TA")))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.labId").value(lab.toString()))
        .andExpect(jsonPath("$.submissions").value(3))
        .andExpect(jsonPath("$.submissionsSentToModel").value(2))
        .andExpect(jsonPath("$.modelCalls").value(3))
        .andExpect(jsonPath("$.modelCallCostUsd").value(0.0009))
        .andExpect(jsonPath("$.modelAttempts").value(3))
        .andExpect(jsonPath("$.modelAttemptsWithoutPrice").value(1))
        .andExpect(jsonPath("$.modelAttemptCostUsd").value(0.0007));
  }

  @Test
  void labWithoutModelCallsReportsZeros() throws Exception {
    submission(lab);

    mvc.perform(get(PATH, lab).with(actor(ta, "TA")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.submissions").value(1))
        .andExpect(jsonPath("$.submissionsSentToModel").value(0))
        .andExpect(jsonPath("$.modelCalls").value(0))
        .andExpect(jsonPath("$.modelCallCostUsd").value(0))
        .andExpect(jsonPath("$.modelAttempts").value(0))
        .andExpect(jsonPath("$.modelAttemptsWithoutPrice").value(0))
        .andExpect(jsonPath("$.modelAttemptCostUsd").value(0));
  }

  @Test
  void onlyTheTaOfTheLabsClassMayRead() throws Exception {
    mvc.perform(get(PATH, lab).with(actor(otherTa, "TA")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:lab-not-found"));
    mvc.perform(get(PATH, lab).with(actor(student, "STUDENT")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:forbidden-role"));
    mvc.perform(get(PATH, lab)).andExpect(status().isUnauthorized());
    mvc.perform(get(PATH, "not-a-uuid").with(actor(ta, "TA")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:invalid-request"));
  }

  private UUID user(String role) {
    UUID id = UUID.randomUUID();
    jdbc.sql("insert into users (id, role, display_name) values (?, ?, 'User')")
        .params(id, role)
        .update();
    return id;
  }

  private UUID lab(UUID classId) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into labs (id, class_id, title, opens_at, due_at)
            values (?, ?, 'Sort', now() - interval '1 day', now() + interval '1 day')
            """)
        .params(id, classId)
        .update();
    return id;
  }

  private UUID submission(UUID labId) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            insert into submissions
              (id, lab_id, student_id, idempotency_key, code, size_bytes, submitted_at)
            values (?, ?, ?, ?, 'int main() {}', 13, now())
            """)
        .params(id, labId, student, id.toString())
        .update();
    return id;
  }

  private void modelCall(UUID submission, String cost) {
    jdbc.sql(
            """
            insert into model_calls (id, submission_id, model, latency_ms, cost_usd, outcome)
            values (?, ?, 'fake-model', 10, cast(? as numeric), 'ok')
            """)
        .params(UUID.randomUUID(), submission, cost)
        .update();
  }

  private void attempt(UUID submission, int number, String cost) {
    jdbc.sql(
            """
            insert into checker_model_attempts
              (call_id, attempt, submission_id, model, outcome, latency_ms, estimated_cost_usd)
            values (?, ?, ?, 'fake-model', 'ok', 10, cast(? as numeric))
            """)
        .params(UUID.randomUUID(), number, submission, cost)
        .update();
  }

  private static RequestPostProcessor actor(UUID id, String role) {
    return jwt().jwt(token -> token.subject(id.toString()).claim("role", role));
  }
}
