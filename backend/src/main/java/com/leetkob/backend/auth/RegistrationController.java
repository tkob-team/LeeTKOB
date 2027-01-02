package com.leetkob.backend.auth;

import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ProblemType;
import com.leetkob.backend.problem.RetryAfterException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/** {@code POST /auth/register}: a student creates their own account (docs/contract/register.md). */
@RestController
class RegistrationController {

  private static final Set<String> FIELDS =
      Set.of("email", "password", "displayName", "studentCode");
  private static final Pattern STUDENT_CODE = Pattern.compile("[0-9A-Z]{5,20}");

  /** The only role that can be had without an administrator; never read from the request. */
  private static final String ROLE = "STUDENT";

  private final JdbcClient jdbc;
  private final PasswordEncoder passwords;
  private final TokenIssuer tokens;
  private final LoginAttempts attempts;
  private final RegistrationLimiter limiter;
  private final JsonMapper json;

  RegistrationController(
      JdbcClient jdbc,
      PasswordEncoder passwords,
      TokenIssuer tokens,
      LoginAttempts attempts,
      RegistrationLimiter limiter,
      JsonMapper json) {
    this.jdbc = jdbc;
    this.passwords = passwords;
    this.tokens = tokens;
    this.attempts = attempts;
    this.limiter = limiter;
    this.json = json;
  }

  @PostMapping("/auth/register")
  ResponseEntity<Map<String, Object>> register(HttpServletRequest request) throws IOException {
    JsonRequest body = JsonRequest.read(request, json, FIELDS);
    String email = AdminUserController.checkEmail(body.text("email"));
    final String password = PasswordRules.check("password", body.text("password"));
    final String displayName = AdminUserController.checkDisplayName(body.text("displayName"));
    String studentCode = body.text("studentCode").strip().toUpperCase(Locale.ROOT);
    if (!STUDENT_CODE.matcher(studentCode).matches()) {
      throw JsonRequest.invalid("studentCode", "Must be 5 to 20 letters and digits.");
    }

    // A 409 tells that an account exists, so refused registrations are limited like failed
    // sign-ins. The prefix keeps the two counts apart.
    String address = request.getRemoteAddr();
    String refusals = "register " + address;
    attempts
        .retryAfter(email, refusals)
        .ifPresent(wait -> {
          throw tooMany(wait);
        });
    limiter
        .admit(address)
        .ifPresent(wait -> {
          throw tooMany(wait);
        });

    UUID id = UUID.randomUUID();
    int inserted =
        jdbc.sql(
                """
                insert into users (id, email, display_name, role, password_hash, student_code)
                select :id, :email, :name, :role, :hash, :code
                where not exists (select 1 from users where lower(email) = :email)
                on conflict do nothing
                """)
            .param("id", id)
            .param("email", email)
            .param("name", displayName)
            .param("role", ROLE)
            .param("hash", passwords.encode(password))
            .param("code", studentCode)
            .update();
    if (inserted == 0) {
      attempts.failed(email, refusals);
      boolean emailTaken =
          jdbc.sql("select exists (select 1 from users where lower(email) = ?)")
              .param(email)
              .query(Boolean.class)
              .single();
      throw emailTaken
          ? new ApiException(
              ProblemType.EMAIL_ALREADY_EXISTS, "An account with this email already exists.")
          : new ApiException(
              ProblemType.STUDENT_CODE_ALREADY_EXISTS,
              "An account with this student number already exists.");
    }
    Map<String, Object> answer = new LinkedHashMap<>();
    answer.put("token", tokens.issue(id, ROLE));
    answer.put("role", ROLE);
    answer.put("displayName", displayName);
    answer.put("mustChangePassword", false);
    return ResponseEntity.status(HttpStatus.CREATED)
        .cacheControl(CacheControl.noStore())
        .body(answer);
  }

  private static RetryAfterException tooMany(Duration wait) {
    long seconds = Math.max(1, (wait.toMillis() + 999) / 1000);
    return new RetryAfterException(
        ProblemType.TOO_MANY_ATTEMPTS,
        "Too many registrations. Try again in " + seconds + " seconds.",
        seconds);
  }
}
