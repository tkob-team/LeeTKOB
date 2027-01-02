package com.leetkob.backend.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Registrations per client address in the last hour, kept in memory (one API instance). The limit
 * leaves room for a whole class behind one campus address; each one costs a BCrypt hash.
 */
@Component
class RegistrationLimiter {

  static final Duration WINDOW = Duration.ofHours(1);

  private final Clock clock;
  private final int max;
  private final Map<String, Deque<Instant>> admitted = new HashMap<>();

  RegistrationLimiter(Clock clock, @Value("${leetkob.registrations.max-per-hour:200}") int max) {
    this.clock = clock;
    this.max = max;
  }

  /** Counts one registration, or returns how long this address has to wait. */
  synchronized Optional<Duration> admit(String address) {
    Instant now = clock.instant();
    admitted
        .values()
        .forEach(times -> {
          while (!times.isEmpty() && !times.peekFirst().plus(WINDOW).isAfter(now)) {
            times.pollFirst();
          }
        });
    admitted.values().removeIf(Deque::isEmpty);
    Deque<Instant> times = admitted.computeIfAbsent(address, key -> new ArrayDeque<>());
    if (times.size() >= max) {
      return Optional.of(Duration.between(now, times.peekFirst().plus(WINDOW)));
    }
    times.addLast(now);
    return Optional.empty();
  }
}
