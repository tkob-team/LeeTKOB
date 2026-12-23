package com.leetkob.backend.judge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.leetkob.backend.judge.DockerSandbox.ContainerState;
import com.leetkob.backend.judge.DockerSandbox.Outcome;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class DockerSandboxOomInspectionTest {

  private static final String START = "2026-12-23T11:30:00Z";
  private static final String FINISH = "2026-12-23T11:30:01Z";

  @Test
  void parseContainerStatePreservesEmptyTrailingErrorField() {
    ContainerState state =
        DockerSandbox.parseContainerState("exited\t137\ttrue\t" + START + "\t" + FINISH + "\t\n");

    assertThat(state.status()).isEqualTo("exited");
    assertThat(state.exitCode()).isEqualTo("137");
    assertThat(state.oomKilled()).isTrue();
    assertThat(state.startedAt()).isEqualTo(START);
    assertThat(state.finishedAt()).isEqualTo(FINISH);
    assertThat(state.error()).isEmpty();
  }

  @Test
  void parseContainerStateKeepsNonEmptyErrorMessage() {
    ContainerState state =
        DockerSandbox.parseContainerState(
            "exited\t137\tfalse\t" + START + "\t" + FINISH + "\tcontainer killed\r\n");

    assertThat(state.oomKilled()).isFalse();
    assertThat(state.error()).isEqualTo("container killed");
  }

  @Test
  void parseContainerStateRejectsMalformedFieldCount() {
    assertThatThrownBy(() -> DockerSandbox.parseContainerState("exited\t137\tfalse\n"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("invalid sandbox OOM state");
  }

  @Test
  void parseContainerStateRejectsNonBooleanOomFlag() {
    assertThatThrownBy(() ->
            DockerSandbox.parseContainerState(
                "exited\t137\tmaybe\t" + START + "\t" + FINISH + "\t\n"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("invalid sandbox OOM state");
  }

  @Test
  void immediateOomKilledReturnsMemoryInOneAttemptWithoutSleeping() {
    List<Long> sleeps = new ArrayList<>();
    AtomicInteger calls = new AtomicInteger();

    Outcome outcome =
        DockerSandbox.resolveOutcome(
            137,
            false,
            false,
            "leetkob-judge-test",
            name -> {
              calls.incrementAndGet();
              return new ContainerState("exited", "137", true, START, FINISH, "");
            },
            sleeps::add);

    assertThat(outcome).isEqualTo(Outcome.MEMORY);
    assertThat(calls.get()).isEqualTo(1);
    assertThat(sleeps).isEmpty();
  }

  @Test
  void delayedOomKilledOnThirdAttemptReturnsMemory() {
    List<Long> sleeps = new ArrayList<>();
    AtomicInteger calls = new AtomicInteger();

    Outcome outcome =
        DockerSandbox.resolveOutcome(
            137,
            false,
            false,
            "leetkob-judge-test",
            name -> {
              boolean oom = calls.incrementAndGet() >= 3;
              return new ContainerState("exited", "137", oom, START, FINISH, "");
            },
            sleeps::add);

    assertThat(outcome).isEqualTo(Outcome.MEMORY);
    assertThat(calls.get()).isEqualTo(3);
    assertThat(sleeps).containsExactly(50L, 100L);
  }

  @Test
  void persistentFalseOomThrowsInfrastructureFailureWithContainerState() {
    List<Long> sleeps = new ArrayList<>();
    AtomicInteger calls = new AtomicInteger();

    assertThatThrownBy(() ->
            DockerSandbox.resolveOutcome(
                137,
                false,
                false,
                "leetkob-judge-test",
                name -> {
                  calls.incrementAndGet();
                  return new ContainerState(
                      "exited", "137", false, START, FINISH, "external SIGKILL");
                },
                sleeps::add))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Sandbox infrastructure exit code: 137")
        .hasMessageContaining("status=exited")
        .hasMessageContaining("dockerExitCode=137")
        .hasMessageContaining("oomKilled=false")
        .hasMessageContaining("attempts=4")
        .hasMessageContaining("error=external SIGKILL");

    assertThat(calls.get()).isEqualTo(4);
    assertThat(sleeps).containsExactly(50L, 100L, 150L);
  }

  @Test
  void compileExit137AndOutputExceededDoNotInspectContainerState() {
    AtomicInteger calls = new AtomicInteger();
    DockerSandbox.StateInspector inspector =
        name -> {
          calls.incrementAndGet();
          return new ContainerState("exited", "137", false, START, FINISH, "");
        };

    assertThat(
            DockerSandbox.resolveOutcome(
                137, true, false, "leetkob-judge-test", inspector, ms -> {}))
        .isEqualTo(Outcome.MEMORY);
    assertThat(
            DockerSandbox.resolveOutcome(
                137, false, true, "leetkob-judge-test", inspector, ms -> {}))
        .isEqualTo(Outcome.OUTPUT);
    assertThat(calls.get()).isZero();
  }
}
