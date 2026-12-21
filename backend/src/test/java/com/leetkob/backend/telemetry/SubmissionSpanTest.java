package com.leetkob.backend.telemetry;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class SubmissionSpanTest {
  @Test
  void rootAndWorkerShareTraceWithoutPrivateFields() {
    UUID submission = UUID.fromString("12345678-1234-4234-9234-123456789abc");
    Instant start = Instant.parse("2026-12-22T00:00:00Z");
    Instant end = start.plusMillis(12);
    String rootId = SubmissionSpan.rootId(submission);
    var json = JsonMapper.builder().build();
    var root =
        json.readTree(
                SubmissionSpan.payload(
                    submission, "api", "submission.accept", rootId, "", start, end))
            .at("/resourceSpans/0/scopeSpans/0/spans/0");
    var worker =
        json.readTree(
                SubmissionSpan.payload(
                    submission,
                    "judge-worker",
                    "judge.grade",
                    "abcdef0123456789",
                    rootId,
                    start,
                    end))
            .at("/resourceSpans/0/scopeSpans/0/spans/0");
    assertThat(root.get("traceId").asString()).isEqualTo("12345678123442349234123456789abc");
    assertThat(worker.get("traceId")).isEqualTo(root.get("traceId"));
    assertThat(worker.get("parentSpanId")).isEqualTo(root.get("spanId"));
    assertThat(root.has("parentSpanId")).isFalse();
    assertThat(worker.get("attributes").size()).isEqualTo(1);
    assertThat(
            Long.parseLong(worker.get("endTimeUnixNano").asString())
                - Long.parseLong(worker.get("startTimeUnixNano").asString()))
        .isEqualTo(12_000_000);
  }
}
