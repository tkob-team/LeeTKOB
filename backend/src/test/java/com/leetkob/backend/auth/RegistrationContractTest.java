package com.leetkob.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** {@code POST /auth/register}, as specified in docs/contract/register.md. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RegistrationContractTest {

  private static final String PROBLEM = "urn:leetkob:problem:";

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;
  @Autowired private JsonMapper json;
  @Autowired private LoginAttempts attempts;
  @Autowired private TokenIssuer tokens;

  @BeforeEach
  void seed() {
    attempts.clear();
    jdbc.sql("truncate submissions, labs, class_members, class_tas, classes, users cascade")
        .update();
  }

  @Test
  void studentRegistersJoinsWithTheInviteCodeAndSignsInAgain() throws Exception {
    UUID classId = UUID.randomUUID();
    jdbc.sql("insert into classes (id, name, invite_code) values (?, 'Web', ?)")
        .params(classId, "i".repeat(32))
        .update();
    JsonNode session =
        json.readTree(
            register(body("  An.Nguyen@Truong.edu.vn ", "b2312a5x"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$.role").value("STUDENT"))
                .andExpect(jsonPath("$.displayName").value("Nguyễn An"))
                .andExpect(jsonPath("$.mustChangePassword").value(false))
                .andReturn()
                .getResponse()
                .getContentAsByteArray());
    String bearer = "Bearer " + session.get("token").stringValue();
    mvc.perform(get("/classes").header("Authorization", bearer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(0));
    mvc.perform(
            post("/classes/join")
                .header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"inviteCode\":\"" + "i".repeat(32) + "\"}"))
        .andExpect(status().isOk());
    send("/auth/login", Map.of("email", "an.nguyen@truong.edu.vn", "password", "long enough"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.role").value("STUDENT"));

    UUID admin = UUID.randomUUID();
    jdbc.sql("insert into users (id, role) values (?, 'ADMIN')").param(admin).update();
    mvc.perform(
            get("/admin/classes/" + classId + "/members")
                .header("Authorization", "Bearer " + tokens.issue(admin, "ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].email").value("an.nguyen@truong.edu.vn"))
        .andExpect(jsonPath("$[0].studentCode").value("B2312A5X"));
  }

  @Test
  void nobodyChoosesTheirRoleOrAnotherField() throws Exception {
    for (String field : List.of("role", "id", "mustChangePassword", "classId")) {
      Map<String, String> body = body("a@truong.edu.vn", "23120001");
      body.put(field, "ADMIN");
      rejected(body, "body");
    }
    assertThat(users()).isZero();
  }

  @Test
  void invalidFieldsAreNamed() throws Exception {
    for (String email : List.of("plain", "a@b", "a b@truong.edu.vn")) {
      rejected(with("email", email), "email");
    }
    for (String password : List.of("7 chars", " ".repeat(9), "x".repeat(73))) {
      rejected(with("password", password), "password");
    }
    for (String name : List.of(" ", "x".repeat(101), "a\nb")) {
      rejected(with("displayName", name), "displayName");
    }
    for (String code : List.of("1234", "1".repeat(21), "2312 001", "23120-01", "２３１２０００１")) {
      rejected(with("studentCode", code), "studentCode");
    }
    for (String field : List.of("email", "password", "displayName", "studentCode")) {
      Map<String, String> body = body("a@truong.edu.vn", "23120001");
      body.remove(field);
      rejected(body, field);
    }
    mvc.perform(post("/auth/register").contentType(MediaType.TEXT_PLAIN).content("{}"))
        .andExpect(status().isUnsupportedMediaType());
    assertThat(users()).isZero();
  }

  @Test
  void takenEmailOrStudentNumberConflictsAndChangesNothing() throws Exception {
    jdbc.sql(
            "insert into users (id, role, email, display_name, password_hash, student_code)"
                + " values (?, 'TA', 'Old@Truong.edu.vn', 'Old', 'hash', '23120001')")
        .param(UUID.randomUUID())
        .update();
    register(body("old@truong.edu.vn", "23120002"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value(PROBLEM + "email-already-exists"))
        .andExpect(jsonPath("$.token").doesNotExist());
    register(body("new@truong.edu.vn", "23120001"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value(PROBLEM + "student-code-already-exists"));
    assertThat(
            jdbc.sql("select email || role || display_name || password_hash from users")
                .query(String.class)
                .list())
        .containsExactly("Old@Truong.edu.vnTAOldhash");
  }

  @Test
  void refusalsAreLimitedPerAddressAndDoNotBlockSigningIn() throws Exception {
    register(body("taken@truong.edu.vn", "23120001")).andExpect(status().isCreated());
    for (int i = 0; i < LoginAttempts.MAX_ADDRESS_FAILURES; i++) {
      register(body("guess" + i + "@truong.edu.vn", "23120001")).andExpect(status().isConflict());
    }
    register(body("fresh@truong.edu.vn", "23129999"))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists("Retry-After"))
        .andExpect(jsonPath("$.type").value(PROBLEM + "too-many-attempts"));
    send("/auth/login", Map.of("email", "taken@truong.edu.vn", "password", "long enough"))
        .andExpect(status().isOk());
  }

  @Test
  void wholeClassRegistersFromOneAddress() throws Exception {
    for (int i = 0; i < 80; i++) {
      register(body("sv" + i + "@truong.edu.vn", "2312" + (1000 + i)))
          .andExpect(status().isCreated());
    }
  }

  @Test
  void simultaneousRequestsForOneStudentNumberCreateOneAccount() throws Exception {
    List<Callable<Integer>> calls = new ArrayList<>();
    for (int i = 0; i < 4; i++) {
      Map<String, String> body = body("same" + i + "@truong.edu.vn", "23120001");
      calls.add(() -> register(body).andReturn().getResponse().getStatus());
    }
    List<Integer> statuses = new ArrayList<>();
    try (var pool = Executors.newFixedThreadPool(4)) {
      for (var future : pool.invokeAll(calls)) {
        statuses.add(future.get());
      }
    }
    assertThat(statuses).containsExactlyInAnyOrder(201, 409, 409, 409);
    assertThat(users()).isEqualTo(1);
  }

  private static Map<String, String> body(String email, String studentCode) {
    Map<String, String> body = new TreeMap<>();
    body.put("email", email);
    body.put("password", "long enough");
    body.put("displayName", " Nguyễn An ");
    body.put("studentCode", studentCode);
    return body;
  }

  private static Map<String, String> with(String field, String value) {
    Map<String, String> body = body("a@truong.edu.vn", "23120001");
    body.put(field, value);
    return body;
  }

  private ResultActions register(Map<String, String> body) throws Exception {
    return send("/auth/register", body);
  }

  private ResultActions send(String path, Map<String, String> body) throws Exception {
    return mvc.perform(
        post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
  }

  private void rejected(Map<String, String> body, String field) throws Exception {
    register(body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value(PROBLEM + "invalid-request"))
        .andExpect(jsonPath("$.errors[0].field").value(field));
  }

  private int users() {
    return jdbc.sql("select count(*) from users").query(Integer.class).single();
  }
}
