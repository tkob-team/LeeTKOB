package com.leetkob.backend.submission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;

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

/** One student cannot hold every live-status slot: a few streams each, the oldest gives way. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SubmissionStreamLimitTest {

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;
  @Autowired private SubmissionEvents events;

  private UUID lab;
  private UUID alice;
  private UUID bob;
  private UUID aliceSubmission;
  private UUID bobSubmission;

  @BeforeEach
  void seed() {
    jdbc.sql(
            "truncate model_calls, submissions, labs, class_members, class_tas, classes, users"
                + " cascade")
        .update();
    alice = user();
    bob = user();
    UUID classId = UUID.randomUUID();
    lab = UUID.randomUUID();
    jdbc.sql("insert into classes (id, name) values (?, 'Home')").param(classId).update();
    jdbc.sql("insert into class_members values (?, ?), (?, ?)")
        .params(classId, alice, classId, bob)
        .update();
    jdbc.sql(
            "insert into labs (id, class_id, title, statement_md, opens_at, due_at) values (?, ?,"
                + " 'Open', 's', now() - interval '1 hour', now() + interval '1 day')")
        .params(lab, classId)
        .update();
    aliceSubmission = queued(alice);
    bobSubmission = queued(bob);
  }

  @Test
  void aStudentKeepsAtMostThreeOpenStreams() throws Exception {
    for (int i = 0; i < 3; i++) {
      open(alice, aliceSubmission);
      assertThat(events.openStreams(alice)).isEqualTo(i + 1);
    }
    open(alice, aliceSubmission);
    assertThat(events.openStreams(alice)).isEqualTo(3);
  }

  @Test
  void anotherStudentIsNotCountedAgainstTheFirst() throws Exception {
    for (int i = 0; i < 3; i++) {
      open(alice, aliceSubmission);
    }
    for (int i = 0; i < 3; i++) {
      open(bob, bobSubmission);
    }
    assertThat(events.openStreams(alice)).isEqualTo(3);
    assertThat(events.openStreams(bob)).isEqualTo(3);
  }

  @Test
  void aStudentOpeningManyStreamsDoesNotExhaustTheGlobalLimit() throws Exception {
    for (int i = 0; i < 70; i++) {
      open(alice, aliceSubmission);
    }
    open(bob, bobSubmission);
    assertThat(events.openStreams(bob)).isEqualTo(1);
    assertThat(events.openStreams(alice)).isEqualTo(3);
  }

  private void open(UUID student, UUID submission) throws Exception {
    mvc.perform(
            get("/labs/{lab}/submissions/{submission}/events", lab, submission)
                .accept("text/event-stream")
                .with(actor(student)))
        .andExpect(request().asyncStarted());
  }

  private UUID queued(UUID student) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            "insert into submissions (id, lab_id, student_id, idempotency_key, code, size_bytes,"
                + " submitted_at) values (?, ?, ?, ?, 'x', 1, now())")
        .params(id, lab, student, id.toString())
        .update();
    jdbc.sql("insert into judge_jobs (submission_id, enqueued_at) values (?, now())")
        .param(id)
        .update();
    return id;
  }

  private UUID user() {
    UUID id = UUID.randomUUID();
    jdbc.sql("insert into users (id, role) values (?, 'STUDENT')").param(id).update();
    return id;
  }

  private static RequestPostProcessor actor(UUID id) {
    return jwt()
        .jwt(token ->
            token
                .subject(id.toString())
                .claim("role", "STUDENT")
                .expiresAt(Instant.now().plusSeconds(3600)));
  }
}
