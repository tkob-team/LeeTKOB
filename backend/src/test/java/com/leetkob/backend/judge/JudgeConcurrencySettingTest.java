package com.leetkob.backend.judge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** JUDGE_CONCURRENCY: one job at a time unless set, never more than the proxy serves. */
class JudgeConcurrencySettingTest {

  @Test
  void unsetOrBlankMeansOneJobAtATime() {
    assertThat(JudgeWorkerApplication.concurrency(null)).isEqualTo(1);
    assertThat(JudgeWorkerApplication.concurrency("")).isEqualTo(1);
    assertThat(JudgeWorkerApplication.concurrency("  ")).isEqualTo(1);
  }

  @Test
  void acceptsOneAndTwo() {
    assertThat(JudgeWorkerApplication.concurrency("1")).isEqualTo(1);
    assertThat(JudgeWorkerApplication.concurrency(" 2 ")).isEqualTo(2);
  }

  @Test
  void theLimitIsWhatTheSandboxProxyServesAtOnce() {
    assertThat(JudgeWorkerApplication.MAX_CONCURRENCY).isEqualTo(SandboxProxy.SLOTS).isEqualTo(2);
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "3", "-1", "two", "1.5"})
  void rejectsValuesOutsideOneToTheProxySlots(String value) {
    assertThatThrownBy(() -> JudgeWorkerApplication.concurrency(value))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("JUDGE_CONCURRENCY");
  }
}
