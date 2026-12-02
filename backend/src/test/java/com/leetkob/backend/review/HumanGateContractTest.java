package com.leetkob.backend.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Public HTTP seams from docs/contract/human-gate.md. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class HumanGateContractTest {

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;

  private UUID ta;
  private UUID otherTa;
  private UUID student;
  private UUID admin;
  private UUID classId;
  private UUID lab;
  private UUID submission;

  @BeforeEach
  void seed() {
    jdbc.sql("truncate submissions, labs, class_members, class_tas, classes, users cascade")
        .update();
    ta = user("TA");
    otherTa = user("TA");
    student = user("STUDENT");
    admin = user("ADMIN");
    classId = UUID.randomUUID();
    UUID otherClass = UUID.randomUUID();
    lab = UUID.randomUUID();
    submission = UUID.randomUUID();
    jdbc.sql("insert into classes (id, name) values (?, 'Gate'), (?, 'Other')")
        .params(classId, otherClass)
        .update();
    jdbc.sql("insert into class_tas values (?, ?), (?, ?)")
        .params(classId, ta, otherClass, otherTa)
        .update();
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
  }

  @Test
  void unsureNeedsConcreteDecisionAndViolationNeedsEvidence() throws Exception {
    finding("unsure", "[]", "timeout");
    String path = "/labs/{lab}/findings/{submission}/C1/review";

    mvc.perform(
            put(path, lab, submission)
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"decision":"accept","finalVerdict":"violation",
                     "evidence":[{"line":1,"text":"sort(a);"}],"reason":"Reviewed"}
                    """))
        .andExpect(status().isBadRequest());
    mvc.perform(
            put(path, lab, submission)
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"decision":"reject","finalVerdict":"pass",
                     "evidence":[],"reason":"Unsure must use change"}
                    """))
        .andExpect(status().isBadRequest());
    mvc.perform(
            put(path, lab, submission)
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"decision":"change","finalVerdict":"violation",
                     "evidence":[],"reason":"Reviewed"}
                    """))
        .andExpect(status().isBadRequest());
    mvc.perform(
            put(path, lab, submission)
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"decision":"change","finalVerdict":"violation",
                     "evidence":[{"line":0,"text":"sort(a);"}],"reason":"Bad line"}
                    """))
        .andExpect(status().isBadRequest());
    mvc.perform(
            put(path, lab, submission)
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"decision":"change","finalVerdict":"violation",
                     "evidence":[{"line":1,"text":"sort(a);"}],"reason":"   "}
                    """))
        .andExpect(status().isBadRequest());
    mvc.perform(
            put(path, lab, submission)
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"decision":"change","finalVerdict":"violation",
                     "evidence":[{"line":1,"text":"sort(a);"}],"reason":"  Confirmed by TA  "}
                    """))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.proposedVerdict").value("unsure"))
        .andExpect(jsonPath("$.finalVerdict").value("violation"))
        .andExpect(jsonPath("$.reason").value("Confirmed by TA"))
        .andExpect(jsonPath("$.reviewerId").value(ta.toString()));
  }

  @Test
  void sampledAndUnqueuedPassesCanBeChangedWithEveryDecisionAudited() throws Exception {
    jdbc.sql("insert into lab_constraints values (?, 'C2', 2, 'No global', 2)").param(lab).update();
    finding("pass", "[]", null);
    jdbc.sql(
            """
            insert into findings
              (submission_id, constraint_code, verdict, source, evidence, reason)
            values (?, 'C2', 'pass', 'hard_rule', '[]', 'clean')
            """)
        .param(submission)
        .update();
    jdbc.sql(
            """
            update findings
            set queued_for_review = true, sampled_for_review = true
            where submission_id = ? and constraint_code = 'C1'
            """)
        .param(submission)
        .update();

    mvc.perform(
            put("/labs/{lab}/findings/{submission}/C2/review", lab, submission)
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"decision":"change","finalVerdict":"violation",
                     "evidence":[{"line":2,"text":"int global;"}],
                     "reason":"Found a missed global"}
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.proposedVerdict").value("pass"))
        .andExpect(jsonPath("$.finalVerdict").value("violation"));

    mvc.perform(
            put("/labs/{lab}/findings/{submission}/C2/review", lab, submission)
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"decision":"change","finalVerdict":"pass",
                     "evidence":[],"reason":"The global is permitted here"}
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.proposedVerdict").value("violation"))
        .andExpect(jsonPath("$.finalVerdict").value("pass"));

    assertThat(
            jdbc.sql(
                    """
                    select proposed_verdict || '->' || final_verdict
                    from finding_reviews
                    where submission_id = ? and constraint_code = 'C2'
                    order by reviewed_at, id
                    """)
                .param(submission)
                .query(String.class)
                .list())
        .containsExactly("pass->violation", "violation->pass");

    mvc.perform(
            put("/labs/{lab}/findings/{submission}/C1/review", lab, submission)
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"decision":"reject","finalVerdict":"violation",
                     "evidence":[{"line":1,"text":"sort(a);"}],"reason":"Missed banned sort"}
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.decision").value("reject"))
        .andExpect(jsonPath("$.proposedVerdict").value("pass"))
        .andExpect(jsonPath("$.finalVerdict").value("violation"))
        .andExpect(jsonPath("$.evidence[0].line").value(1));
  }

  @Test
  void repeatedReviewAppendsAuditEventAndLocksAfterPublish() throws Exception {
    finding("violation", "[{\"line\":1,\"text\":\"sort(a);\"}]", null);
    jdbc.sql("update labs set review_sampled_at = now() where id = ?").param(lab).update();
    String path = "/labs/{lab}/findings/{submission}/C1/review";

    mvc.perform(
            put(path, lab, submission)
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"decision":"accept","finalVerdict":"violation",
                     "evidence":[{"line":1,"text":"sort(a);"}],"reason":"First decision"}
                    """))
        .andExpect(status().isOk());

    mvc.perform(
            put(path, lab, submission)
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"decision":"reject","finalVerdict":"pass",
                     "evidence":[],"reason":"Second decision overrides"}
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.finalVerdict").value("pass"));

    int auditCount =
        jdbc.sql("select count(*) from finding_reviews where submission_id = ?")
            .param(submission)
            .query(Integer.class)
            .single();
    assertThat(auditCount).isEqualTo(2);
    String storedProposal =
        jdbc.sql("select verdict from findings where submission_id = ? and constraint_code = 'C1'")
            .param(submission)
            .query(String.class)
            .single();
    assertThat(storedProposal).isEqualTo("violation");

    mvc.perform(post("/labs/{lab}/publish", lab).with(actor(ta, "TA"))).andExpect(status().isOk());

    mvc.perform(
            put(path, lab, submission)
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"decision":"change","finalVerdict":"violation",
                     "evidence":[{"line":1,"text":"sort(a);"}],"reason":"Too late"}
                    """))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:lab-already-published"));
  }

  @Test
  void publishWaitsForTheGateThenIsIdempotent() throws Exception {
    finding("violation", "[{\"line\":1,\"text\":\"sort(a);\"}]", null);
    jdbc.sql("update labs set review_sampled_at = now() where id = ?").param(lab).update();

    mvc.perform(post("/labs/{lab}/publish", lab).with(actor(ta, "TA")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:review-incomplete"))
        .andExpect(jsonPath("$.pendingReviews").value(1));
    Integer publishedCount =
        jdbc.sql("select count(*) from labs where id = ? and published_at is not null")
            .param(lab)
            .query(Integer.class)
            .single();
    assertThat(publishedCount).isZero();

    mvc.perform(
            put("/labs/{lab}/findings/{submission}/C1/review", lab, submission)
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"decision":"accept","finalVerdict":"violation",
                     "evidence":[{"line":1,"text":"sort(a);"}],"reason":"Confirmed"}
                    """))
        .andExpect(status().isOk());
    String first =
        mvc.perform(post("/labs/{lab}/publish", lab).with(actor(ta, "TA")))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.publishedAt").isString())
            .andReturn()
            .getResponse()
            .getContentAsString();
    mvc.perform(post("/labs/{lab}/publish", lab).with(actor(ta, "TA")))
        .andExpect(status().isOk())
        .andExpect(
            content -> assertThat(content.getResponse().getContentAsString()).isEqualTo(first));
  }

  @Test
  void publishBeforeDeadlineOrBeforeSamplingIsRejected() throws Exception {
    jdbc.sql("update labs set due_at = now() + interval '1 hour' where id = ?").param(lab).update();
    mvc.perform(post("/labs/{lab}/publish", lab).with(actor(ta, "TA")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:lab-not-ended"));

    jdbc.sql("update labs set due_at = now() - interval '1 hour' where id = ?").param(lab).update();
    mvc.perform(post("/labs/{lab}/publish", lab).with(actor(ta, "TA")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:review-incomplete"))
        .andExpect(jsonPath("$.pendingReviews").value(1));
  }

  @Test
  void concurrentPublishProducesOneConsistentState() throws Exception {
    jdbc.sql("update labs set review_sampled_at = now() where id = ?").param(lab).update();
    CountDownLatch ready = new CountDownLatch(2);
    CountDownLatch go = new CountDownLatch(1);
    try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
      List<Future<MvcResult>> futures = new ArrayList<>();
      for (int i = 0; i < 2; i++) {
        Callable<MvcResult> task =
            () -> {
              ready.countDown();
              go.await();
              return mvc.perform(post("/labs/{lab}/publish", lab).with(actor(ta, "TA")))
                  .andReturn();
            };
        futures.add(pool.submit(task));
      }
      ready.await();
      go.countDown();
      String first = futures.get(0).get().getResponse().getContentAsString();
      String second = futures.get(1).get().getResponse().getContentAsString();
      assertThat(futures.get(0).get().getResponse().getStatus()).isEqualTo(200);
      assertThat(futures.get(1).get().getResponse().getStatus()).isEqualTo(200);
      assertThat(second).isEqualTo(first);
    }
  }

  @Test
  void anotherClassStudentAdminStaleRoleAndInvalidUuidAreRejected() throws Exception {
    finding("violation", "[{\"line\":1,\"text\":\"sort(a);\"}]", null);
    UUID unknownLab = UUID.randomUUID();
    String reviewBody =
        """
        {"decision":"accept","finalVerdict":"violation",
         "evidence":[{"line":1,"text":"sort(a);"}],"reason":"Confirmed"}
        """;

    mvc.perform(post("/labs/{lab}/publish", lab).with(actor(otherTa, "TA")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:lab-not-found"));
    mvc.perform(post("/labs/{lab}/publish", unknownLab).with(actor(ta, "TA")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:lab-not-found"));
    mvc.perform(
            put("/labs/{lab}/findings/{submission}/C1/review", lab, submission)
                .with(actor(otherTa, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(reviewBody))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:lab-not-found"));

    mvc.perform(post("/labs/{lab}/publish", lab).with(actor(student, "STUDENT")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:forbidden-role"));
    mvc.perform(post("/labs/{lab}/publish", lab).with(actor(admin, "ADMIN")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:forbidden-role"));
    mvc.perform(
            put("/labs/{lab}/findings/{submission}/C1/review", lab, submission)
                .with(actor(student, "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(reviewBody))
        .andExpect(status().isForbidden());

    mvc.perform(post("/labs/{lab}/publish", lab).with(actor(student, "TA")))
        .andExpect(status().isUnauthorized());
    mvc.perform(post("/labs/{lab}/publish", lab).with(actor(UUID.randomUUID(), "TA")))
        .andExpect(status().isUnauthorized());
    mvc.perform(post("/labs/not-a-uuid/publish").with(actor(ta, "TA")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:invalid-request"));
    mvc.perform(
            put("/labs/{lab}/findings/not-a-uuid/C1/review", lab)
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(reviewBody))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:invalid-request"));
  }

  @Test
  void signedTokenWithMalformedSubjectIsUnauthorizedForReviewAndPublish() throws Exception {
    finding("violation", "[{\"line\":1,\"text\":\"sort(a);\"}]", null);
    String token = signedToken("not-a-uuid", "TA");
    String reviewBody =
        """
        {"decision":"accept","finalVerdict":"violation",
         "evidence":[{"line":1,"text":"sort(a);"}],"reason":"Confirmed"}
        """;

    mvc.perform(
            put("/labs/{lab}/findings/{submission}/C1/review", lab, submission)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(reviewBody))
        .andExpect(status().isUnauthorized())
        .andExpect(header().string("WWW-Authenticate", "Bearer"))
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:unauthenticated"));
    mvc.perform(post("/labs/{lab}/publish", lab).header("Authorization", "Bearer " + token))
        .andExpect(status().isUnauthorized())
        .andExpect(header().string("WWW-Authenticate", "Bearer"))
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:unauthenticated"));
  }

  private UUID user(String role) {
    UUID id = UUID.randomUUID();
    jdbc.sql("insert into users (id, role) values (?, ?)").params(id, role).update();
    return id;
  }

  private void finding(String verdict, String evidence, String cause) {
    jdbc.sql(
            """
            insert into findings
              (submission_id, constraint_code, verdict, source, evidence, reason, unsure_cause)
            values (?, 'C1', ?, 'hard_rule', cast(? as jsonb), 'checker reason', ?)
            """)
        .params(submission, verdict, evidence, cause)
        .update();
  }

  private static RequestPostProcessor actor(UUID id, String role) {
    return jwt().jwt(token -> token.subject(id.toString()).claim("role", role));
  }

  private static String signedToken(String subject, String role) throws Exception {
    SignedJWT jwt =
        new SignedJWT(
            new JWSHeader(JWSAlgorithm.HS256),
            new JWTClaimsSet.Builder()
                .subject(subject)
                .claim("role", role)
                .expirationTime(Date.from(Instant.now().plusSeconds(3600)))
                .build());
    jwt.sign(new MACSigner(TestcontainersConfiguration.JWT_SECRET));
    return jwt.serialize();
  }
}
