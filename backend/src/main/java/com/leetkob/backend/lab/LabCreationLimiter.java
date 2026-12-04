package com.leetkob.backend.lab;

import com.leetkob.backend.problem.ProblemType;
import com.leetkob.backend.problem.RetryAfterException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Sliding window of lab creations per TA, kept in memory (one API instance). */
@Component
class LabCreationLimiter {

  private final Clock clock;
  private final int max;
  private final Duration window;
  private final Map<UUID, Deque<Instant>> created = new HashMap<>();

  @Autowired
  LabCreationLimiter(Clock clock, @Value("${leetkob.labs.max-per-hour:10}") int max) {
    this(clock, max, Duration.ofHours(1));
  }

  LabCreationLimiter(Clock clock, int max, Duration window) {
    this.clock = clock;
    this.max = max;
    this.window = window;
  }

  /** Throws a 429 problem with the seconds to wait when the TA has used the window up. */
  synchronized void check(UUID ta) {
    Instant now = clock.instant();
    Deque<Instant> times = created.get(ta);
    if (times == null) {
      return;
    }
    while (!times.isEmpty() && !times.peekFirst().plus(window).isAfter(now)) {
      times.pollFirst();
    }
    if (times.isEmpty()) {
      created.remove(ta);
      return;
    }
    if (times.size() >= max) {
      long seconds =
          Math.max(
              1, (Duration.between(now, times.peekFirst().plus(window)).toMillis() + 999) / 1000);
      throw new RetryAfterException(
          ProblemType.LAB_RATE_LIMIT,
          "At most " + max + " labs can be created per hour. Try again in " + seconds + " seconds.",
          seconds);
    }
  }

  /** Counts one created lab against the TA. */
  synchronized void record(UUID ta) {
    created.computeIfAbsent(ta, key -> new ArrayDeque<>()).addLast(clock.instant());
  }
}
