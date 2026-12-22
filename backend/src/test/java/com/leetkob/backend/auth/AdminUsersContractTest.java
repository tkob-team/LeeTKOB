package com.leetkob.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import com.leetkob.backend.auth.AdminUserService.CreatedAccount;
import com.leetkob.backend.auth.AdminUserService.NewAccount;
import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ProblemType;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** {@code POST /admin/users}, as specified in docs/contract/admin-users.md. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class AdminUsersContractTest {

  private static final String PATH = "/admin/users";
  private static final String PROBLEM = "urn:leetkob:problem:";

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;
  @Autowired private JsonMapper json;
  @Autowired private TokenIssuer tokens;
  @Autowired private PasswordEncoder passwords;
  @Autowired private LoginAttempts attempts;
  @Autowired private AdminUserService service;
  @Autowired private LoggingSystem logging;

  private UUID admin;

  @BeforeEach
  void seed() {
    attempts.clear();
    jdbc.sql(
            "truncate model_calls, submissions, labs, class_members, class_tas, classes, users"
                + " cascade")
        .update();
    admin = user("ADMIN", "admin@truong.edu.vn");
  }

  @ParameterizedTest
  @ValueSource(strings = {"TA", "STUDENT"})
  void createsAnAccountThatSignsInWithTheTemporaryPassword(String role) throws Exception {
    JsonNode created =
        read(
            create(body("  New.User@Truong.EDU.vn ", "  Nguyễn Thị Mới  ", role))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$.email").value("new.user@truong.edu.vn"))
                .andExpect(jsonPath("$.displayName").value("Nguyễn Thị Mới"))
                .andExpect(jsonPath("$.role").value(role)));
    String password = created.get("temporaryPassword").stringValue();
    assertThat(password).matches("[A-Za-z0-9_-]{24}");

    String hash =
        jdbc.sql("select password_hash from users where id = ?::uuid and role = ?")
            .params(created.get("id").stringValue(), role)
            .query(String.class)
            .single();
    assertThat(hash).startsWith("$2").doesNotContain(password);
    assertThat(passwords.matches(password, hash)).isTrue();

    mvc.perform(
            post("/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    json.writeValueAsString(
                        Map.of("email", "NEW.user@truong.edu.vn", "password", password))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.role").value(role))
        .andExpect(jsonPath("$.displayName").value("Nguyễn Thị Mới"));
  }

  @Test
  void newTaIsListedForAssignmentWithoutThePassword() throws Exception {
    create(body("ta@truong.edu.vn", "TA", "TA")).andExpect(status().isCreated());
    mvc.perform(get("/admin/tas").header("Authorization", bearer(admin, "ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].email").value("ta@truong.edu.vn"))
        .andExpect(jsonPath("$[0].temporaryPassword").doesNotExist());
    mvc.perform(get(PATH).header("Authorization", bearer(admin, "ADMIN")))
        .andExpect(status().isMethodNotAllowed());
  }

  @Test
  void everyPasswordIsDifferent() {
    Set<String> seen = new HashSet<>();
    for (int i = 0; i < 5; i++) {
      seen.add(service.create(new NewAccount("u" + i + "@a.vn", "U", "TA")).temporaryPassword());
    }
    assertThat(seen).hasSize(5);
  }

  @Test
  void existingEmailInAnyCaseConflictsAndTheAccountKeepsItsData() throws Exception {
    UUID old = user("STUDENT", "Old.Student@Truong.edu.vn");
    jdbc.sql("update users set password_hash = 'old-hash', display_name = 'Old' where id = ?")
        .param(old)
        .update();
    create(body("old.student@truong.edu.vn", "New", "TA"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value(PROBLEM + "email-already-exists"))
        .andExpect(jsonPath("$.temporaryPassword").doesNotExist());
    create(body("ADMIN@truong.edu.vn", "New", "TA")).andExpect(status().isConflict());
    assertThat(
            jdbc.sql(
                    "select email || '|' || password_hash || '|' || display_name || '|' || role"
                        + " from users where id = ?")
                .param(old)
                .query(String.class)
                .single())
        .isEqualTo("Old.Student@Truong.edu.vn|old-hash|Old|STUDENT");
    assertThat(users()).isEqualTo(2);
  }

  @Test
  void simultaneousRequestsForOneEmailCreateOneAccount() throws Exception {
    int callers = 6;
    CyclicBarrier start = new CyclicBarrier(callers);
    Callable<Object> call =
        () -> {
          start.await();
          try {
            return service.create(new NewAccount("same@truong.edu.vn", "Same", "TA"));
          } catch (ApiException e) {
            return e.type();
          }
        };
    List<Object> results = new java.util.ArrayList<>();
    try (var pool = Executors.newFixedThreadPool(callers)) {
      for (Future<Object> future : pool.invokeAll(java.util.Collections.nCopies(callers, call))) {
        results.add(future.get());
      }
    }
    List<CreatedAccount> created =
        results.stream()
            .filter(CreatedAccount.class::isInstance)
            .map(CreatedAccount.class::cast)
            .toList();
    assertThat(created).hasSize(1);
    assertThat(results).filteredOn(ProblemType.EMAIL_ALREADY_EXISTS::equals).hasSize(callers - 1);
    // The password that was returned is the one that was stored.
    String hash =
        jdbc.sql("select password_hash from users where email = 'same@truong.edu.vn'")
            .query(String.class)
            .single();
    assertThat(passwords.matches(created.getFirst().temporaryPassword(), hash)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "   ",
        "plain",
        "@truong.edu.vn",
        "a@",
        "a@b",
        "a b@truong.edu.vn",
        "a@b@truong.edu.vn",
        ".a@truong.edu.vn",
        "a..b@truong.edu.vn",
        "a@-truong.vn",
        "a@truong..vn",
        "a\n@truong.edu.vn",
        "tên@truong.edu.vn"
      })
  void invalidEmailIsRejected(String email) throws Exception {
    rejected(body(email, "Name", "TA"), "email");
  }

  @Test
  void emailAndDisplayNameLimits() throws Exception {
    String domain = "@truong.edu.vn";
    create(body("a".repeat(254 - domain.length()) + domain, "x".repeat(100), "TA"))
        .andExpect(status().isCreated());
    rejected(body("a".repeat(255 - domain.length()) + domain, "Name", "TA"), "email");
    rejected(body("b@truong.edu.vn", "x".repeat(101), "TA"), "displayName");
    for (String name : List.of("", "  ", "a\nb", "a\tb", "a\u0000b", "a\u007fb", "a\u0085b")) {
      rejected(body("b@truong.edu.vn", name, "TA"), "displayName");
    }
    rejectedRaw(
        "{\"email\":\"b@truong.edu.vn\",\"displayName\":\"a\\ud800\",\"role\":\"TA\"}",
        "displayName");
  }

  @ParameterizedTest
  @ValueSource(strings = {"ADMIN", "ta", "", " TA", "TEACHER"})
  void onlyTaAndStudentCanBeCreated(String role) throws Exception {
    rejected(body("b@truong.edu.vn", "Name", role), "role");
  }

  @Test
  void unknownFieldsWrongTypesAndBrokenBodiesAreRejected() throws Exception {
    Map<String, Object> withPassword = body("b@truong.edu.vn", "Name", "TA");
    withPassword.put("password", "chosen-by-client");
    rejected(withPassword, "body");
    for (String field : List.of("email", "displayName", "role")) {
      Map<String, Object> missing = body("b@truong.edu.vn", "Name", "TA");
      missing.remove(field);
      rejected(missing, field);
      for (Object wrong : new Object[] {null, 1, true, List.of("TA")}) {
        Map<String, Object> bad = body("b@truong.edu.vn", "Name", "TA");
        bad.put(field, wrong);
        rejected(bad, field);
      }
    }
    for (String raw : List.of("", "[]", "null", "{", "\"TA\"")) {
      rejectedRaw(raw, "body");
    }
    rejectedRaw("{\"email\":\"" + "a".repeat(4096) + "\"}", "body");
    mvc.perform(
            post(PATH)
                .header("Authorization", bearer(admin, "ADMIN"))
                .contentType(MediaType.TEXT_PLAIN)
                .content("{}"))
        .andExpect(status().isUnsupportedMediaType());
    assertThat(users()).isEqualTo(1);
  }

  @Test
  void taAndStudentAreForbiddenWhateverTheBody() throws Exception {
    UUID ta = user("TA", "ta@truong.edu.vn");
    UUID student = user("STUDENT", "sv@truong.edu.vn");
    for (String content : List.of(json.writeValueAsString(body("b@a.vn", "N", "TA")), "{")) {
      send(bearer(ta, "TA"), content)
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.type").value(PROBLEM + "class-access-denied"));
      send(bearer(student, "STUDENT"), content)
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.type").value(PROBLEM + "class-access-denied"));
    }
    assertThat(users()).isEqualTo(3);
  }

  @Test
  void missingTokenUnknownUserOrChangedRoleIsUnauthenticated() throws Exception {
    String content = json.writeValueAsString(body("b@a.vn", "N", "TA"));
    mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(content))
        .andExpect(status().isUnauthorized());
    send(bearer(UUID.randomUUID(), "ADMIN"), content).andExpect(status().isUnauthorized());
    UUID demoted = user("TA", "demoted@truong.edu.vn");
    send(bearer(demoted, "ADMIN"), content)
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.type").value(PROBLEM + "unauthenticated"));
    assertThat(users()).isEqualTo(2);
  }

  @Test
  void thePasswordIsNeverLoggedEvenAtTraceLevel(CapturedOutput output) throws Exception {
    List<String> loggers = List.of("org.springframework", "com.leetkob");
    String password;
    try {
      loggers.forEach(name -> logging.setLogLevel(name, LogLevel.TRACE));
      password =
          read(create(body("log@truong.edu.vn", "Log", "TA")).andExpect(status().isCreated()))
              .get("temporaryPassword")
              .stringValue();
    } finally {
      loggers.forEach(name -> logging.setLogLevel(name, null));
    }
    // The body was logged, through a toString that leaves the password out.
    assertThat(output.getAll()).contains("CreatedAccount[id=").doesNotContain(password);
    assertThat(new CreatedAccount(admin, "a@a.vn", "A", "TA", password).toString())
        .doesNotContain(password);
  }

  private static Map<String, Object> body(String email, String displayName, String role) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("email", email);
    body.put("displayName", displayName);
    body.put("role", role);
    return body;
  }

  private ResultActions create(Map<String, Object> body) throws Exception {
    return send(bearer(admin, "ADMIN"), json.writeValueAsString(body));
  }

  private void rejected(Map<String, Object> body, String field) throws Exception {
    rejectedRaw(json.writeValueAsString(body), field);
  }

  private void rejectedRaw(String content, String field) throws Exception {
    send(bearer(admin, "ADMIN"), content)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value(PROBLEM + "invalid-request"))
        .andExpect(jsonPath("$.errors[0].field").value(field));
  }

  private ResultActions send(String authorization, String content) throws Exception {
    return mvc.perform(
        post(PATH)
            .header("Authorization", authorization)
            .contentType(MediaType.APPLICATION_JSON)
            .content(content));
  }

  private JsonNode read(ResultActions actions) throws Exception {
    return json.readTree(
        actions
            .andReturn()
            .getResponse()
            .getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
  }

  private String bearer(UUID user, String role) {
    return "Bearer " + tokens.issue(user, role);
  }

  private int users() {
    return jdbc.sql("select count(*) from users").query(Integer.class).single();
  }

  private UUID user(String role, String email) {
    UUID id = UUID.randomUUID();
    jdbc.sql("insert into users (id, role, email) values (?, ?, ?)")
        .params(id, role, email)
        .update();
    return id;
  }
}
