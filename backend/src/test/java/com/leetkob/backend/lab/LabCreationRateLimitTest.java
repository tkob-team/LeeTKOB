package com.leetkob.backend.lab;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import com.leetkob.backend.problem.RetryAfterException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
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

/** A TA can create at most ten labs per hour; the eleventh is 429 with Retry-After. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LabCreationRateLimitTest {

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;
  @Autowired private JsonMapper json;

  private UUID ta;
  private UUID otherTa;
  private UUID classId;
  private UUID otherClass;

  @BeforeEach
  void seed() {
    jdbc.sql(
            "truncate model_calls, submissions, labs, class_members, class_tas, classes, users"
                + " cascade")
        .update();
    ta = user();
    otherTa = user();
    classId = UUID.randomUUID();
    otherClass = UUID.randomUUID();
    jdbc.sql("insert into classes (id, name) values (?, 'A'), (?, 'B')")
        .params(classId, otherClass)
        .update();
    jdbc.sql("insert into class_tas values (?, ?), (?, ?), (?, ?)")
        .params(classId, ta, otherClass, ta, otherClass, otherTa)
        .update();
  }

  @Test
  void theEleventhLabInAnHourIsRefusedWithRetryAfter() throws Exception {
    for (int i = 0; i < 10; i++) {
      create(ta, classId, valid()).andExpect(status().isCreated());
    }
    create(ta, classId, valid())
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:lab-rate-limit"))
        .andExpect(header().exists("Retry-After"));
    assertThat(jdbc.sql("select count(*) from labs").query(Long.class).single()).isEqualTo(10L);
  }

  @Test
  void theLimitIsPerTaAcrossClassesAndOtherTasAreNotAffected() throws Exception {
    for (int i = 0; i < 5; i++) {
      create(ta, classId, valid()).andExpect(status().isCreated());
      create(ta, otherClass, valid()).andExpect(status().isCreated());
    }
    create(ta, otherClass, valid()).andExpect(status().isTooManyRequests());
    create(otherTa, otherClass, valid()).andExpect(status().isCreated());
  }

  @Test
  void rejectedRequestsDoNotUseTheQuota() throws Exception {
    for (int i = 0; i < 15; i++) {
      create(ta, classId, Map.of("title", "")).andExpect(status().isBadRequest());
    }
    create(ta, classId, valid()).andExpect(status().isCreated());
  }

  @Test
  void labCountsAgainAfterTheHourPasses() {
    var now = new Instant[] {Instant.parse("2026-12-03T10:00:00Z")};
    Clock clock =
        new Clock() {
          @Override
          public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
          }

          @Override
          public Clock withZone(java.time.ZoneId zone) {
            return this;
          }

          @Override
          public Instant instant() {
            return now[0];
          }
        };
    var limiter = new LabCreationLimiter(clock, 2, Duration.ofHours(1));
    UUID who = UUID.randomUUID();
    limiter.check(who);
    limiter.record(who);
    now[0] = now[0].plusSeconds(600);
    limiter.check(who);
    limiter.record(who);
    assertThatThrownBy(() -> limiter.check(who))
        .isInstanceOfSatisfying(
            RetryAfterException.class, e -> assertThat(e.seconds()).isEqualTo(3000));
    now[0] = now[0].plusSeconds(3000);
    limiter.check(who);
  }

  private ResultActions create(UUID actor, UUID in, Map<String, Object> body) throws Exception {
    return mvc.perform(
        post("/classes/{id}/labs", in)
            .with(actor(actor))
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body)));
  }

  private static Map<String, Object> valid() {
    return Map.of(
        "title", "Sorting",
        "statementMd", "# Sort",
        "opensAt", "2026-11-24T08:00:00+07:00",
        "dueAt", "2026-12-01T16:59:59Z",
        "tests", List.of(Map.of("input", "1\n", "expectedOutput", "1\n")));
  }

  private UUID user() {
    UUID id = UUID.randomUUID();
    jdbc.sql("insert into users (id, role) values (?, 'TA')").param(id).update();
    return id;
  }

  private static RequestPostProcessor actor(UUID id) {
    return jwt().jwt(token -> token.subject(id.toString()).claim("role", "TA"));
  }
}
