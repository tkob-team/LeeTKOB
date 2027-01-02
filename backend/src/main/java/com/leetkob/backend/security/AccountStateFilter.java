package com.leetkob.backend.security;

import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ProblemType;
import com.leetkob.backend.problem.Problems;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Applies the state of the account to a valid token (docs/contract/passwords.md): a token older
 * than the last password is 401, and an account with a temporary password may only change it. It
 * runs for every path, so an endpoint added later is covered too. Not a bean: Spring Boot would
 * also run it outside the security chain.
 */
final class AccountStateFilter extends OncePerRequestFilter {

  private record State(boolean mustChangePassword, Instant tokensValidAfter) {}

  /** Public answers, where a token that the browser happens to send does not matter. */
  private static final Set<String> PUBLIC = Set.of("/auth/login", "/auth/register", "/version");

  private static final String CHANGE_PASSWORD = "/auth/password";

  private final JdbcClient jdbc;
  private final Problems problems;

  AccountStateFilter(JdbcClient jdbc, Problems problems) {
    this.jdbc = jdbc;
    this.problems = problems;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    Optional<ApiException> refusal = refusal(request);
    if (refusal.isPresent()) {
      write(response, problems.response(refusal.get(), request.getRequestURI()));
    } else {
      chain.doFilter(request, response);
    }
  }

  private Optional<ApiException> refusal(HttpServletRequest request) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    String path = request.getRequestURI().substring(request.getContextPath().length());
    if (authentication == null
        || !(authentication.getPrincipal() instanceof Jwt jwt)
        || PUBLIC.contains(path)) {
      return Optional.empty();
    }
    // An unknown user is left to the endpoint, which answers 401 as before.
    State state = state(jwt.getSubject()).orElse(new State(false, null));
    if (state.tokensValidAfter() != null
        && jwt.getIssuedAt() != null
        && jwt.getIssuedAt().isBefore(state.tokensValidAfter())) {
      return Optional.of(
          new ApiException(ProblemType.UNAUTHENTICATED, "The password changed after this token."));
    }
    if (state.mustChangePassword() && !CHANGE_PASSWORD.equals(path)) {
      return Optional.of(
          new ApiException(
              ProblemType.PASSWORD_CHANGE_REQUIRED, "Replace the temporary password first."));
    }
    return Optional.empty();
  }

  private Optional<State> state(String subject) {
    return jdbc.sql("select must_change_password, tokens_valid_after from users where id = ?")
        .param(UUID.fromString(subject))
        .query((row, number) -> {
          var validAfter = row.getTimestamp("tokens_valid_after");
          return new State(
              row.getBoolean("must_change_password"),
              validAfter == null ? null : validAfter.toInstant());
        })
        .optional();
  }

  static void write(HttpServletResponse response, ResponseEntity<byte[]> problem)
      throws IOException {
    response.setStatus(problem.getStatusCode().value());
    problem
        .getHeaders()
        .forEach((name, values) -> values.forEach(v -> response.addHeader(name, v)));
    response.getOutputStream().write(problem.getBody());
  }
}
