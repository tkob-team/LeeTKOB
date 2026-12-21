package com.leetkob.backend.judge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.leetkob.backend.judge.DockerSandbox.Execution;
import com.leetkob.backend.judge.DockerSandbox.Outcome;
import com.leetkob.backend.judge.JudgeQueue.Claim;
import com.leetkob.backend.judge.JudgeQueue.LimitCause;
import com.leetkob.backend.judge.JudgeQueue.Result;
import com.leetkob.backend.judge.JudgeQueue.TestResult;
import com.leetkob.backend.judge.JudgeQueue.Verdict;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * Red team D-01b and D-02: the verdict set is unchanged, and each test result names the limit that
 * ended it, so a sleeping program is not reported as a CPU overrun and too much output is not
 * reported as a crash (docs/contract/get-student-judge-status.md).
 */
class DockerJudgeLimitCauseTest {

  private static final Claim CLAIM =
      new Claim(UUID.randomUUID(), UUID.randomUUID(), "int main() {}", UUID.randomUUID());

  @ParameterizedTest
  @CsvSource({
    "CPU, TLE, CPU",
    "WALL, TLE, WALL",
    "MEMORY, MLE, MEMORY",
    "OUTPUT, RE, OUTPUT",
  })
  void eachLimitKeepsItsVerdictAndNamesItsCause(Outcome outcome, Verdict verdict, LimitCause cause)
      throws Exception {
    Result result = grade(outcome);

    assertThat(result.verdict()).isEqualTo(verdict);
    assertThat(result.tests()).containsExactly(new TestResult(1, verdict, cause));
  }

  @ParameterizedTest
  @CsvSource({"PROGRAM_ERROR, RE", "OK, AC"})
  void runsNotEndedByLimitsHaveNoCause(Outcome outcome, Verdict verdict) throws Exception {
    Result result = grade(outcome);

    assertThat(result.tests()).containsExactly(new TestResult(1, verdict, null));
  }

  @Test
  void everyTestOfRunCarriesItsOwnCause() throws Exception {
    Result result = grade(Outcome.OK, Outcome.WALL, Outcome.OUTPUT, Outcome.PROGRAM_ERROR);

    assertThat(result.verdict()).isEqualTo(Verdict.TLE);
    assertThat(result.tests())
        .containsExactly(
            new TestResult(1, Verdict.AC, null),
            new TestResult(2, Verdict.TLE, LimitCause.WALL),
            new TestResult(3, Verdict.RE, LimitCause.OUTPUT),
            new TestResult(4, Verdict.RE, null));
  }

  @Test
  void storedJsonNamesTheCauseInLowerCaseAndOmitsItWhenThereIsNone() {
    JsonMapper json = JsonMapper.builder().build();
    Result result =
        new Result(
            Verdict.TLE,
            List.of(
                new TestResult(1, Verdict.AC), new TestResult(2, Verdict.TLE, LimitCause.WALL)));

    String stored = json.writeValueAsString(result);

    assertThat(stored)
        .isEqualTo(
            "{\"verdict\":\"TLE\",\"tests\":[{\"number\":1,\"verdict\":\"AC\"},"
                + "{\"number\":2,\"verdict\":\"TLE\",\"cause\":\"wall\"}]}");
    assertThat(json.readValue(stored, Result.class)).isEqualTo(result);
  }

  @Test
  void resultStoredBeforeCausesExistedStillReads() {
    JsonMapper json = JsonMapper.builder().build();

    Result old =
        json.readValue(
            "{\"verdict\":\"RE\",\"tests\":[{\"number\":1,\"verdict\":\"RE\"}]}", Result.class);

    assertThat(old.tests()).containsExactly(new TestResult(1, Verdict.RE, null));
  }

  @Test
  void causeMustMatchTheVerdict() {
    assertThatThrownBy(() -> new TestResult(1, Verdict.RE, LimitCause.WALL))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new TestResult(1, Verdict.TLE, LimitCause.MEMORY))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static Result grade(Outcome... outcomes) throws Exception {
    DockerSandbox sandbox = mock(DockerSandbox.class);
    when(sandbox.compile(anyString())).thenReturn(new Execution(Outcome.OK, new byte[0], "c"));
    var runs = new ArrayList<Execution>();
    for (Outcome outcome : outcomes) {
      byte[] stdout = outcome == Outcome.OK ? "42\n".getBytes(StandardCharsets.UTF_8) : new byte[0];
      runs.add(new Execution(outcome, stdout, "r"));
    }
    var first = runs.getFirst();
    var rest = runs.subList(1, runs.size()).toArray(Execution[]::new);
    when(sandbox.run(any(), anyString(), anyInt(), anyInt())).thenReturn(first, rest);

    JudgeQueue queue = mock(JudgeQueue.class);
    when(queue.renew(any(), any())).thenReturn(true);
    var judge =
        new DockerJudge(jdbcWithTests(outcomes.length), queue, sandbox, Duration.ofMinutes(1));
    return judge.grade(CLAIM);
  }

  @SuppressWarnings("unchecked")
  private static JdbcClient jdbcWithTests(int count) throws Exception {
    ResultSet row = mock(ResultSet.class);
    when(row.getString("input")).thenReturn("");
    when(row.getString("expected_output")).thenReturn("42\n");
    when(row.getInt("cpu_time_ms")).thenReturn(1000);
    when(row.getInt("memory_mb")).thenReturn(64);

    JdbcClient jdbc = mock(JdbcClient.class);
    JdbcClient.StatementSpec statement = mock(JdbcClient.StatementSpec.class);
    when(jdbc.sql(anyString())).thenReturn(statement);
    when(statement.param(any())).thenReturn(statement);
    when(statement.query(any(RowMapper.class)))
        .thenAnswer(invocation -> {
          RowMapper<Object> mapper = invocation.getArgument(0);
          var rows = new ArrayList<Object>();
          for (int i = 0; i < count; i++) {
            rows.add(mapper.mapRow(row, i));
          }
          JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
          when(query.list()).thenReturn(rows);
          return query;
        });
    return jdbc;
  }
}
