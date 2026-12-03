package com.leetkob.backend.problem;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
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

/** Text that PostgreSQL cannot store, or a control character, is rejected with 400 (not 500). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ControlCharacterContractTest {

  private static final List<String> BAD = List.of("\u0000", "\u0007");

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;
  @Autowired private JsonMapper json;

  private UUID admin;
  private UUID ta;
  private UUID student;
  private UUID classId;
  private UUID lab;

  @BeforeEach
  void seed() {
    jdbc.sql(
            "truncate model_calls, submissions, labs, class_members, class_tas, classes, users"
                + " cascade")
        .update();
    admin = user("ADMIN");
    ta = user("TA");
    student = user("STUDENT");
    classId = UUID.randomUUID();
    lab = UUID.randomUUID();
    jdbc.sql("insert into classes (id, name) values (?, 'Home')").param(classId).update();
    jdbc.sql("insert into class_tas values (?, ?)").params(classId, ta).update();
    jdbc.sql("insert into class_members values (?, ?)").params(classId, student).update();
    jdbc.sql(
            "insert into labs (id, class_id, title, statement_md, opens_at, due_at) values (?, ?,"
                + " 'Open', 's', now() - interval '1 hour', now() + interval '1 day')")
        .params(lab, classId)
        .update();
  }

  @Test
  void classNameWithControlCharacterIsRejected() throws Exception {
    for (String bad : BAD) {
      mvc.perform(
              post("/classes")
                  .with(actor(admin, "ADMIN"))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(json.writeValueAsString(Map.of("name", "Class" + bad + "A"))))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.type").value("urn:leetkob:problem:invalid-request"));
    }
  }

  @Test
  void labTextFieldsWithControlCharacterAreRejected() throws Exception {
    for (String bad : BAD) {
      lab(body -> body.put("title", "T" + bad), "title");
      lab(body -> body.put("statementMd", "S" + bad), "statementMd");
      lab(
          body -> body.put("tests", List.of(Map.of("input", "1" + bad, "expectedOutput", "1"))),
          "tests[0].input");
      lab(
          body -> body.put("tests", List.of(Map.of("input", "1", "expectedOutput", "1" + bad))),
          "tests[0].expectedOutput");
      lab(
          body ->
              body.put(
                  "constraints", List.of(Map.of("code", "C1", "text", "No" + bad, "deduction", 1))),
          "constraints[0].text");
    }
  }

  @Test
  void tabNewlineAndCarriageReturnStayAllowedInLabText() throws Exception {
    mvc.perform(
            post("/classes/{id}/labs", classId)
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        labBody(body -> body.put("statementMd", "line\t1\r\nline 2\n")))))
        .andExpect(status().isCreated());
  }

  @Test
  void submissionCodeWithControlCharacterIsRejectedButTabsAndNewlinesAreNot() throws Exception {
    for (String bad : BAD) {
      submit("int main() {" + bad + "}")
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.type").value("urn:leetkob:problem:invalid-request"))
          .andExpect(jsonPath("$.errors[0].field").value("code"));
    }
    submit("int main() {\r\n\treturn 0;\n}\n").andExpect(status().isCreated());
  }

  @Test
  void loginEmailWithControlCharacterIsRejected() throws Exception {
    for (String bad : BAD) {
      mvc.perform(
              post("/auth/login")
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      json.writeValueAsString(
                          Map.of("email", "a" + bad + "@example.com", "password", "pw"))))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.type").value("urn:leetkob:problem:invalid-request"))
          .andExpect(jsonPath("$.errors[0].field").value("email"));
    }
  }

  private void lab(Consumer<Map<String, Object>> change, String field) throws Exception {
    mvc.perform(
            post("/classes/{id}/labs", classId)
                .with(actor(ta, "TA"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(labBody(change))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value("urn:leetkob:problem:invalid-request"))
        .andExpect(jsonPath("$.errors[0].field").value(field));
  }

  private static Map<String, Object> labBody(Consumer<Map<String, Object>> change) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("title", "Sorting");
    body.put("statementMd", "# Sort");
    body.put("opensAt", "2026-11-24T08:00:00+07:00");
    body.put("dueAt", "2026-12-01T16:59:59Z");
    body.put("tests", new ArrayList<>(List.of(Map.of("input", "1\n", "expectedOutput", "1\n"))));
    body.put("constraints", new ArrayList<>());
    change.accept(body);
    return body;
  }

  private ResultActions submit(String code) throws Exception {
    return mvc.perform(
        post("/labs/{lab}/submissions", lab)
            .with(actor(student, "STUDENT"))
            .header("Idempotency-Key", UUID.randomUUID().toString())
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("code", code))));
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
