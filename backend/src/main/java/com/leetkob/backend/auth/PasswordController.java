package com.leetkob.backend.auth;

import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ProblemType;
import com.leetkob.backend.problem.RetryAfterException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/** {@code POST /auth/password}: a signed-in user replaces their own password. */
@RestController
class PasswordController {

  private static final Set<String> FIELDS = Set.of("currentPassword", "newPassword");

  private record Account(String passwordHash, String role, String displayName) {}

  private final JdbcClient jdbc;
  private final PasswordEncoder passwords;
  private final TokenIssuer tokens;
  private final LoginAttempts attempts;
  private final JsonMapper json;
  private final Clock clock;

  PasswordController(
      JdbcClient jdbc,
      PasswordEncoder passwords,
      TokenIssuer tokens,
      LoginAttempts attempts,
      JsonMapper json,
      Clock clock) {
    this.jdbc = jdbc;
    this.passwords = passwords;
    this.tokens = tokens;
    this.attempts = attempts;
    this.json = json;
    this.clock = clock;
  }

  @PostMapping("/auth/password")
  ResponseEntity<Map<String, Object>> change(
      @AuthenticationPrincipal Jwt jwt, HttpServletRequest request) throws IOException {
    UUID user = UUID.fromString(jwt.getSubject());
    Account account =
        jdbc.sql("select password_hash, role, display_name from users where id = ?")
            .param(user)
            .query(Account.class)
            .optional()
            .filter(found -> found.role().equals(jwt.getClaimAsString("role")))
            .orElseThrow(() ->
                new ApiException(
                    ProblemType.UNAUTHENTICATED, "The user does not exist or changed role."));
    JsonRequest body = JsonRequest.read(request, json, FIELDS);
    String current = body.text("currentPassword");
    String next = PasswordRules.check("newPassword", body.text("newPassword"));

    // A stolen session must not be a way to guess the password: counted like sign-ins, but apart
    // from them, so that nobody locks the person out of signing in.
    String key = "password:" + user;
    String address = request.getRemoteAddr();
    Optional<Duration> wait = attempts.retryAfter(key, address);
    if (wait.isPresent()) {
      long seconds = Math.max(1, (wait.get().toMillis() + 999) / 1000);
      throw new RetryAfterException(
          ProblemType.TOO_MANY_ATTEMPTS,
          "Too many failed attempts. Try again in " + seconds + " seconds.",
          seconds);
    }
    boolean matches =
        account.passwordHash() != null
            && current.getBytes(StandardCharsets.UTF_8).length <= AuthController.MAX_PASSWORD_BYTES
            && passwords.matches(current, account.passwordHash());
    if (!matches) {
      attempts.failed(key, address);
      // Not a 401: the session is fine, and a 401 makes the browser sign out.
      throw JsonRequest.invalid("currentPassword", "The current password is incorrect.");
    }
    if (next.equals(current)) {
      throw JsonRequest.invalid("newPassword", "Must differ from the current password.");
    }
    Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
    int changed =
        jdbc.sql(
                """
                update users set password_hash = :hash, must_change_password = false,
                                 tokens_valid_after = cast(:now as timestamptz)
                where id = :id and password_hash = :old
                """)
            .param("hash", passwords.encode(next))
            .param("now", now.toString())
            .param("id", user)
            .param("old", account.passwordHash())
            .update();
    if (changed == 0) {
      // Changed or reset by another request in the meantime.
      throw JsonRequest.invalid("currentPassword", "The current password is incorrect.");
    }
    attempts.succeeded(key, address);
    Map<String, Object> answer = new LinkedHashMap<>();
    answer.put("token", tokens.issue(user, account.role()));
    answer.put("role", account.role());
    answer.put("displayName", account.displayName());
    answer.put("mustChangePassword", false);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(answer);
  }
}
