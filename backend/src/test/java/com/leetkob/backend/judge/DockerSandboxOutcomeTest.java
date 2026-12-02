package com.leetkob.backend.judge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.leetkob.backend.judge.DockerSandbox.Outcome;
import org.junit.jupiter.api.Test;

class DockerSandboxOutcomeTest {

  @Test
  void compileContainerSigkillIsClassifiedAsMemory() {
    assertThat(DockerSandbox.decode(137, true)).isEqualTo(Outcome.MEMORY);
  }

  @Test
  void runContainerSigkillAndSupervisorSetupErrorsRemainInfrastructureFailures() {
    assertThatThrownBy(() -> DockerSandbox.decode(137, false))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("137");
    assertThatThrownBy(() -> DockerSandbox.decode(125, true))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("125");
  }
}
