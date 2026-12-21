package com.leetkob.backend.judge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.leetkob.backend.judge.JudgeQueue.Claim;
import com.leetkob.backend.judge.JudgeQueue.LimitCause;
import com.leetkob.backend.judge.JudgeQueue.Result;
import com.leetkob.backend.judge.JudgeQueue.TestResult;
import com.leetkob.backend.judge.JudgeQueue.Verdict;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Red team D-01b in the real sandbox: a program that sleeps 4 s under a 1000 ms CPU limit (wall
 * limit 3000 ms) is TLE because of the wall clock, not the CPU budget. Needs Docker and the sandbox
 * image; runs only with JUDGE_SANDBOX_TESTS=1.
 */
@EnabledIfEnvironmentVariable(named = "JUDGE_SANDBOX_TESTS", matches = "1")
class DockerJudgeWallSandboxTest {

  private final DockerSandbox sandbox =
      new DockerSandbox(
          System.getenv().getOrDefault("JUDGE_SANDBOX_IMAGE", DockerSandbox.DEFAULT_IMAGE));

  @Test
  void sleepingProgramIsTleBecauseOfTheWallClock() throws Exception {
    String code =
        """
        #include <chrono>
        #include <iostream>
        #include <thread>
        int main() {
          std::this_thread::sleep_for(std::chrono::seconds(4));
          std::cout << 0 << '\\n';
        }
        """;
    JudgeQueue queue = mock(JudgeQueue.class);
    when(queue.renew(any(), any())).thenReturn(true);
    var judge = new DockerJudge(oneTestJdbc(), queue, sandbox, Duration.ofMinutes(1));

    Result result =
        judge.grade(new Claim(UUID.randomUUID(), UUID.randomUUID(), code, UUID.randomUUID()));

    assertThat(result.verdict()).isEqualTo(Verdict.TLE);
    assertThat(result.tests()).containsExactly(new TestResult(1, Verdict.TLE, LimitCause.WALL));
  }

  @SuppressWarnings("unchecked")
  private static JdbcClient oneTestJdbc() throws Exception {
    ResultSet row = mock(ResultSet.class);
    when(row.getString("input")).thenReturn("");
    when(row.getString("expected_output")).thenReturn("0\n");
    when(row.getInt("cpu_time_ms")).thenReturn(1000);
    when(row.getInt("memory_mb")).thenReturn(64);

    JdbcClient jdbc = mock(JdbcClient.class);
    JdbcClient.StatementSpec statement = mock(JdbcClient.StatementSpec.class);
    when(jdbc.sql(anyString())).thenReturn(statement);
    when(statement.param(any())).thenReturn(statement);
    when(statement.query(any(RowMapper.class)))
        .thenAnswer(invocation -> {
          RowMapper<Object> mapper = invocation.getArgument(0);
          List<Object> rows = List.of(mapper.mapRow(row, 0));
          JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
          when(query.list()).thenReturn(rows);
          return query;
        });
    return jdbc;
  }
}
