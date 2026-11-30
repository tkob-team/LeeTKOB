package com.leetkob.backend.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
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

/** {@code POST /labs/{labId}/review-sample}, as specified in docs/contract/human-gate.md. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PassSamplingContractTest {

  private static final UUID TA = UUID.fromString("10000000-0000-4000-8000-000000000001");
  private static final UUID OTHER_TA = UUID.fromString("10000000-0000-4000-8000-000000000002");
  private static final UUID STUDENT = UUID.fromString("10000000-0000-4000-8000-000000000003");
  private static final UUID CLASS = UUID.fromString("20000000-0000-4000-8000-000000000001");
  private static final UUID OTHER_CLASS = UUID.fromString("20000000-0000-4000-8000-000000000002");
  private static final UUID LAB = UUID.fromString("30000000-0000-4000-8000-000000000001");
  private static final UUID SUBMISSION = UUID.fromString("40000000-0000-4000-8000-000000000001");
  private static final String PATH = "/labs/{lab}/review-sample";

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;

  @BeforeEach
  void seed() {
    seedScenario(false);
  }

  @Test
  void fixedSeedSamplesCeilingTenPercentIndependentOfInsertionOrder() throws Exception {
    mvc.perform(post(PATH, LAB).with(actor(TA, "TA")))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.labId").value(LAB.toString()))
        .andExpect(jsonPath("$.sampledPasses").value(2));
    List<String> first = sampledCodes();
    assertThat(first).hasSize(2).isNotEqualTo(List.of("C01", "C02"));

    mvc.perform(post(PATH, LAB).with(actor(TA, "TA")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.sampledPasses").value(2));
    assertThat(sampledCodes()).isEqualTo(first);

    seedScenario(true);
    mvc.perform(post(PATH, LAB).with(actor(TA, "TA")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.sampledPasses").value(2));
    assertThat(sampledCodes()).isEqualTo(first);
  }

  @Test
  void samplingWaitsForDeadlineAndCompleteCountedResults() throws Exception {
    jdbc.sql("update labs set due_at = now() + interval '1 hour' where id = ?").param(LAB).update();
    mvc.perform(post(PATH, LAB).with(actor(TA, "TA")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:review-not-ready"));

    jdbc.sql("update labs set due_at = now() - interval '1 hour' where id = ?").param(LAB).update();
    jdbc.sql("delete from findings where submission_id = ? and constraint_code = 'C11'")
        .param(SUBMISSION)
        .update();
    mvc.perform(post(PATH, LAB).with(actor(TA, "TA")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:review-not-ready"));
    assertThat(sampledCodes()).isEmpty();
  }

  @Test
  void oneEligiblePassStillSamplesOne() throws Exception {
    jdbc.sql(
            """
            update findings
            set verdict = 'violation', evidence = '[{"line":1,"text":"x"}]'
            where submission_id = ? and constraint_code <> 'C11'
            """)
        .param(SUBMISSION)
        .update();

    mvc.perform(post(PATH, LAB).with(actor(TA, "TA")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.sampledPasses").value(1));
    assertThat(sampledCodes()).containsExactly("C11");
  }

  @Test
  void onlyAssignedTaCanPrepareTheSample() throws Exception {
    mvc.perform(post(PATH, LAB).with(actor(OTHER_TA, "TA")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:lab-not-found"));
    mvc.perform(post(PATH, LAB).with(actor(STUDENT, "STUDENT")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:forbidden-role"));
    mvc.perform(post("/labs/not-a-uuid/review-sample").with(actor(TA, "TA")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:invalid-request"));
  }

  private void seedScenario(boolean reverseFindings) {
    jdbc.sql("truncate submissions, labs, class_members, class_tas, classes, users cascade")
        .update();
    jdbc.sql("insert into users (id, role) values (?, 'TA'), (?, 'TA'), (?, 'STUDENT')")
        .params(TA, OTHER_TA, STUDENT)
        .update();
    jdbc.sql("insert into classes (id, name) values (?, 'Sampling'), (?, 'Other')")
        .params(CLASS, OTHER_CLASS)
        .update();
    jdbc.sql("insert into class_tas values (?, ?), (?, ?)")
        .params(CLASS, TA, OTHER_CLASS, OTHER_TA)
        .update();
    jdbc.sql("insert into class_members values (?, ?)").params(CLASS, STUDENT).update();
    jdbc.sql(
            """
            insert into labs (id, class_id, title, opens_at, due_at, review_sample_seed)
            values (?, ?, 'Sampling', now() - interval '2 days', now() - interval '1 hour', 42001)
            """)
        .params(LAB, CLASS)
        .update();
    for (int i = 1; i <= 11; i += 1) {
      jdbc.sql(
              """
              insert into lab_constraints (lab_id, code, ordinal, text, deduction)
              values (?, ?, ?, ?, 1)
              """)
          .params(LAB, code(i), i, "Constraint " + i)
          .update();
    }
    jdbc.sql(
            """
            with created as (
              insert into submissions
                (id, lab_id, student_id, idempotency_key, code, size_bytes, submitted_at)
              values (?, ?, ?, ?, 'int main() {}', 13, now() - interval '2 hours')
              returning id, submitted_at
            )
            insert into judge_jobs (submission_id, enqueued_at, finished_at, result)
            select id, submitted_at, now(), '{"verdict":"AC","tests":[]}' from created
            """)
        .params(SUBMISSION, LAB, STUDENT, SUBMISSION.toString())
        .update();
    List<Integer> positions = new ArrayList<>();
    for (int i = 1; i <= 11; i += 1) {
      positions.add(i);
    }
    if (reverseFindings) {
      Collections.reverse(positions);
    }
    for (int i : positions) {
      jdbc.sql(
              """
              insert into findings
                (submission_id, constraint_code, verdict, source, evidence, reason)
              values (?, ?, 'pass', 'model', '[]', 'looks correct')
              """)
          .params(SUBMISSION, code(i))
          .update();
    }
  }

  private List<String> sampledCodes() {
    return jdbc.sql(
            """
            select constraint_code from findings
            where submission_id = ? and sampled_for_review
            order by constraint_code
            """)
        .param(SUBMISSION)
        .query(String.class)
        .list();
  }

  private static String code(int position) {
    return "C" + String.format("%02d", position);
  }

  private static RequestPostProcessor actor(UUID id, String role) {
    return jwt().jwt(token -> token.subject(id.toString()).claim("role", role));
  }
}
