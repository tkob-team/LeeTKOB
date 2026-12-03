package com.leetkob.backend.problem;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** A body that is not the JSON the endpoint expects is a client mistake: 400, never 500. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MalformedBodyContractTest {

  private static final String[] BODIES = {
    "", "{", "null", "[]", "\"text\"", "{\"name\":{}}", "{\"userId\":[1]}", "not json", "{\"a\":"
  };

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;

  private UUID admin;
  private UUID student;
  private UUID ta;

  @BeforeEach
  void seed() {
    jdbc.sql("truncate submissions, labs, class_members, class_tas, classes, users cascade")
        .update();
    admin = user("ADMIN");
    student = user("STUDENT");
    ta = user("TA");
  }

  @Test
  void createClassAnswersProblemJson400() throws Exception {
    for (String body : BODIES) {
      invalid(post("/classes").with(actor(admin, "ADMIN")), body);
    }
  }

  @Test
  void joinClassAnswersProblemJson400() throws Exception {
    for (String body : BODIES) {
      invalid(post("/classes/join").with(actor(student, "STUDENT")), body);
    }
  }

  @Test
  void assignTaAnswersProblemJson400() throws Exception {
    for (String body : BODIES) {
      invalid(post("/classes/{id}/tas", UUID.randomUUID()).with(actor(admin, "ADMIN")), body);
    }
  }

  @Test
  void reviewDecisionAnswersProblemJson400() throws Exception {
    for (String body : BODIES) {
      if (body.startsWith("{\"name\"") || body.startsWith("{\"userId\"")) {
        continue; // well-formed objects: this endpoint ignores unknown fields
      }
      invalid(
          put("/labs/{lab}/findings/{submission}/C1/review", UUID.randomUUID(), UUID.randomUUID())
              .with(actor(ta, "TA")),
          body);
    }
  }

  private void invalid(MockHttpServletRequestBuilder request, String body) throws Exception {
    mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:invalid-request"))
        .andExpect(jsonPath("$.status").value(400));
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
