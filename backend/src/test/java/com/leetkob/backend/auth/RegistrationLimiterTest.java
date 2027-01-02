package com.leetkob.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class RegistrationLimiterTest {

  private static final class MovingClock extends Clock {
    Instant now = Instant.parse("2027-01-02T00:00:00Z");

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }

  @Test
  void limitsOneAddressAndOpensAgainAsTheHourPasses() {
    MovingClock clock = new MovingClock();
    RegistrationLimiter limiter = new RegistrationLimiter(clock, 2);
    assertThat(limiter.admit("a")).isEmpty();
    clock.now = clock.now.plus(Duration.ofMinutes(10));
    assertThat(limiter.admit("a")).isEmpty();
    assertThat(limiter.admit("a")).contains(Duration.ofMinutes(50));
    assertThat(limiter.admit("b")).isEmpty();
    clock.now = clock.now.plus(Duration.ofMinutes(50));
    assertThat(limiter.admit("a")).isEmpty();
    assertThat(limiter.admit("a")).contains(Duration.ofMinutes(10));
  }
}
