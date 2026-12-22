package com.leetkob.backend.auth;

import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ProblemType;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

/** Creates TA and student accounts for an administrator (docs/contract/admin-users.md). */
@Service
class AdminUserService {

  /** 144 random bits: 24 base64url characters, well under the 72 bytes BCrypt reads. */
  private static final int PASSWORD_BYTES = 18;

  private static final SecureRandom RANDOM = new SecureRandom();

  /** A validated request; the email is already trimmed and lower case. */
  record NewAccount(String email, String displayName, String role) {}

  /** The 201 body, and the only place that ever holds the generated password in clear. */
  record CreatedAccount(
      UUID id, String email, String displayName, String role, String temporaryPassword) {

    /** Leaves the password out: Spring logs response bodies with toString at debug level. */
    @Override
    public String toString() {
      return "CreatedAccount[id=" + id + ", role=" + role + "]";
    }
  }

  private final JdbcClient jdbc;
  private final PasswordEncoder passwords;

  AdminUserService(JdbcClient jdbc, PasswordEncoder passwords) {
    this.jdbc = jdbc;
    this.passwords = passwords;
  }

  /** 401 when the caller no longer exists or changed role, 403 when they are not an ADMIN. */
  void requireAdmin(Jwt jwt) {
    String role =
        jdbc.sql("select role from users where id = ?")
            .param(UUID.fromString(jwt.getSubject()))
            .query(String.class)
            .optional()
            .orElseThrow(() -> new ApiException(ProblemType.UNAUTHENTICATED, "User not found."));
    if (!role.equals(jwt.getClaimAsString("role"))) {
      throw new ApiException(ProblemType.UNAUTHENTICATED, "The user's role has changed.");
    }
    if (!"ADMIN".equals(role)) {
      throw new ApiException(ProblemType.CLASS_ACCESS_DENIED, "This action requires role ADMIN.");
    }
  }

  /**
   * Inserts the account with a new random password. {@code lower(email)} finds an older account
   * stored in another case; the unique constraint decides between two requests at the same time.
   */
  CreatedAccount create(NewAccount account) {
    byte[] bytes = new byte[PASSWORD_BYTES];
    RANDOM.nextBytes(bytes);
    String password = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    UUID id = UUID.randomUUID();
    int inserted =
        jdbc.sql(
                """
                insert into users (id, email, display_name, role, password_hash)
                select :id, :email, :name, :role, :hash
                where not exists (select 1 from users where lower(email) = :email)
                on conflict (email) do nothing
                """)
            .param("id", id)
            .param("email", account.email())
            .param("name", account.displayName())
            .param("role", account.role())
            .param("hash", passwords.encode(password))
            .update();
    if (inserted == 0) {
      throw new ApiException(
          ProblemType.EMAIL_ALREADY_EXISTS, "An account with this email already exists.");
    }
    return new CreatedAccount(id, account.email(), account.displayName(), account.role(), password);
  }
}
