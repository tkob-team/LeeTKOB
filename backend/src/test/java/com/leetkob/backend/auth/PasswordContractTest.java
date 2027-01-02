package com.leetkob.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.leetkob.backend.TestcontainersConfiguration;
import java.time.Instant;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Temporary passwords, {@code POST /auth/password} and the reset (docs/contract/passwords.md). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PasswordContractTest {

  private static final String PROBLEM = "urn:leetkob:problem:";
  private static final String OLD = "old password";
  private static final String NEW = "một mật khẩu mới";

  @Autowired private JdbcClient jdbc;
  @Autowired private MockMvc mvc;
  @Autowired private JsonMapper json;
  @Autowired private PasswordEncoder passwords;
  @Autowired private LoginAttempts attempts;
  @Autowired private JwtEncoder encoder;

  private UUID admin;
  private UUID ta;

  @BeforeEach
  void seed() {
    attempts.clear();
    jdbc.sql("truncate submissions, labs, class_members, class_tas, classes, users cascade")
        .update();
    admin = user("ADMIN", "admin@a.vn");
    ta = user("TA", "ta@a.vn");
  }

  @Test
  void newAccountMustReplaceItsTemporaryPassword() throws Exception {
    JsonNode created =
        read(
            post(
                    "/admin/users",
                    login("admin@a.vn", OLD),
                    Map.of("email", "new@a.vn", "displayName", "Mới", "role", "TA"))
                .andExpect(status().isCreated()));
    String temporary = created.get("temporaryPassword").stringValue();
    JsonNode session = read(signIn("new@a.vn", temporary).andExpect(status().isOk()));
    assertThat(session.get("mustChangePassword").booleanValue()).isTrue();
    String token = session.get("token").stringValue();

    for (String path : List.of("/classes", "/admin/tas", "/classes/" + UUID.randomUUID())) {
      mvc.perform(get(path).header("Authorization", "Bearer " + token))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.type").value(PROBLEM + "password-change-required"));
    }
    mvc.perform(get("/version").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());

    JsonNode changed =
        read(
            change(token, temporary, NEW)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$.role").value("TA"))
                .andExpect(jsonPath("$.displayName").value("Mới"))
                .andExpect(jsonPath("$.mustChangePassword").value(false)));
    mvc.perform(
            get("/classes").header("Authorization", "Bearer " + changed.get("token").stringValue()))
        .andExpect(status().isOk());
    signIn("new@a.vn", temporary).andExpect(status().isUnauthorized());
    signIn("new@a.vn", NEW)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mustChangePassword").value(false));
  }

  @Test
  void existingAccountKeepsWorking() throws Exception {
    signIn("ta@a.vn", OLD)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mustChangePassword").value(false));
    mvc.perform(get("/classes").header("Authorization", "Bearer " + login("ta@a.vn", OLD)))
        .andExpect(status().isOk());
  }

  @Test
  void changeEndsTheOtherSessionsOfThisUserOnly() throws Exception {
    String elsewhere = token(ta, "TA", Instant.now().minusSeconds(60));
    String somebody = token(admin, "ADMIN", Instant.now().minusSeconds(60));
    change(login("ta@a.vn", OLD), OLD, NEW).andExpect(status().isOk());
    mvc.perform(get("/classes").header("Authorization", "Bearer " + elsewhere))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.type").value(PROBLEM + "unauthenticated"));
    change(elsewhere, NEW, "yet another one").andExpect(status().isUnauthorized());
    mvc.perform(get("/classes").header("Authorization", "Bearer " + somebody))
        .andExpect(status().isOk());
  }

  @Test
  void wrongCurrentPasswordIsFieldErrorAndLimited() throws Exception {
    String token = login("ta@a.vn", OLD);
    for (int i = 0; i < LoginAttempts.MAX_PAIR_FAILURES; i++) {
      rejected(change(token, "wrong", NEW), "currentPassword");
    }
    change(token, OLD, NEW)
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists("Retry-After"))
        .andExpect(jsonPath("$.type").value(PROBLEM + "too-many-attempts"));
    // Somebody with a stolen session cannot lock the person out of signing in.
    signIn("ta@a.vn", OLD).andExpect(status().isOk());
  }

  @Test
  void newPasswordRules() throws Exception {
    String token = login("ta@a.vn", OLD);
    rejected(change(token, OLD, "7 chars"), "newPassword");
    rejected(change(token, OLD, " ".repeat(9)), "newPassword");
    rejected(change(token, OLD, "ắ".repeat(25)), "newPassword"); // 75 bytes
    rejected(change(token, OLD, "with\nnewline"), "newPassword");
    rejected(change(token, OLD, OLD), "newPassword");
    rejected(post("/auth/password", token, Map.of("newPassword", NEW)), "currentPassword");
    rejected(
        post(
            "/auth/password",
            token,
            Map.of("currentPassword", OLD, "newPassword", NEW, "userId", admin.toString())),
        "body");
    signIn("ta@a.vn", OLD).andExpect(status().isOk());
    change(token, OLD, "ắ".repeat(24)).andExpect(status().isOk()); // 72 bytes
  }

  @Test
  void changingNeedsAnExistingUserWithTheSameRole() throws Exception {
    change(token(UUID.randomUUID(), "TA", Instant.now()), OLD, NEW)
        .andExpect(status().isUnauthorized());
    change(token(ta, "ADMIN", Instant.now()), OLD, NEW).andExpect(status().isUnauthorized());
    mvc.perform(
            MockMvcRequestBuilders.post("/auth/password")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void resetGivesTemporaryPasswordAndEndsTheSessions() throws Exception {
    String session = login("ta@a.vn", OLD);
    JsonNode reset =
        read(
            reset(login("admin@a.vn", OLD), ta.toString())
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.email").value("ta@a.vn"))
                .andExpect(jsonPath("$.role").value("TA")));
    String temporary = reset.get("temporaryPassword").stringValue();
    assertThat(temporary).matches("[A-Za-z0-9_-]{24}");
    // Also a token issued in the very second of the reset.
    mvc.perform(get("/classes").header("Authorization", "Bearer " + session))
        .andExpect(status().isUnauthorized());
    signIn("ta@a.vn", OLD).andExpect(status().isUnauthorized());
  }

  @Test
  void resetPasswordSignsInAndMustBeReplaced() throws Exception {
    jdbc.sql(
            "update users set must_change_password = true,"
                + " tokens_valid_after = now() - interval '1 minute' where id = ?")
        .param(ta)
        .update();
    JsonNode session = read(signIn("ta@a.vn", OLD).andExpect(status().isOk()));
    assertThat(session.get("mustChangePassword").booleanValue()).isTrue();
    change(session.get("token").stringValue(), OLD, NEW).andExpect(status().isOk());
  }

  @Test
  void onlyAdministratorsResetAndOnlyTasAndStudents() throws Exception {
    reset(login("ta@a.vn", OLD), admin.toString())
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.type").value(PROBLEM + "class-access-denied"));
    String token = login("admin@a.vn", OLD);
    for (String id : List.of(admin.toString(), UUID.randomUUID().toString())) {
      reset(token, id)
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.type").value(PROBLEM + "user-not-found"));
    }
    rejected(reset(token, "not-a-uuid"), "userId");
    signIn("admin@a.vn", OLD).andExpect(status().isOk());
  }

  private ResultActions reset(String token, String id) throws Exception {
    return post("/admin/users/" + id + "/password-reset", token, Map.of());
  }

  private ResultActions change(String token, String current, String next) throws Exception {
    return post("/auth/password", token, Map.of("currentPassword", current, "newPassword", next));
  }

  private ResultActions post(String path, String token, Map<String, String> body) throws Exception {
    return mvc.perform(
        MockMvcRequestBuilders.post(path)
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body)));
  }

  private ResultActions signIn(String email, String password) throws Exception {
    return mvc.perform(
        MockMvcRequestBuilders.post("/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", password))));
  }

  private String login(String email, String password) throws Exception {
    return read(signIn(email, password).andExpect(status().isOk())).get("token").stringValue();
  }

  private void rejected(ResultActions result, String field) throws Exception {
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value(PROBLEM + "invalid-request"))
        .andExpect(jsonPath("$.errors[0].field").value(field));
  }

  private JsonNode read(ResultActions result) throws Exception {
    return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
  }

  private String token(UUID user, String role, Instant issuedAt) {
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .subject(user.toString())
            .claim("role", role)
            .issuedAt(issuedAt)
            .expiresAt(issuedAt.plusSeconds(3600))
            .build();
    return encoder
        .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
        .getTokenValue();
  }

  private UUID user(String role, String email) {
    UUID id = UUID.randomUUID();
    jdbc.sql("insert into users (id, role, email, password_hash) values (?, ?, ?, ?)")
        .params(id, role, email, passwords.encode(OLD))
        .update();
    return id;
  }
}
