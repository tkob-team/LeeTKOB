package com.leetkob.backend.telemetry;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import tools.jackson.databind.json.JsonMapper;

/** Best-effort OTLP spans for stages that cross the durable submission queue. */
public final class SubmissionSpan implements AutoCloseable {
  private static final String ENDPOINT = System.getenv("LEETKOB_OTLP_HTTP_ENDPOINT");
  private static final HttpClient HTTP =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Semaphore IN_FLIGHT = new Semaphore(32);
  private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();
  private final UUID submission;
  private final String name;
  private final String service;
  private final String spanId;
  private final String parentId;
  private final String previous;
  private final Instant start;

  private SubmissionSpan(UUID submission, String service, String name) {
    this.submission = submission;
    this.service = service;
    this.name = name;
    this.spanId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    this.previous = CURRENT.get();
    this.parentId = previous == null ? rootId(submission) : previous;
    this.start = Instant.now();
    CURRENT.set(spanId);
  }

  /** Record the request receipt; the submission UUID determines the trace and root span IDs. */
  public static void accepted(UUID submission, Instant received) {
    emit(submission, "api", "submission.accept", rootId(submission), "", received, Instant.now());
  }

  /** The persisted first-claim timestamp measures the durable queue wait. */
  public static void queueWait(UUID submission, Instant queued, Instant claimed) {
    String id = submission.toString().replace("-", "").substring(16);
    emit(submission, "judge-worker", "judge.queue.wait", id, rootId(submission), queued, claimed);
  }

  /** Start a worker step, nesting within any current worker span. */
  public static SubmissionSpan start(UUID submission, String service, String name) {
    return new SubmissionSpan(submission, service, name);
  }

  @Override
  public void close() {
    if (previous == null) {
      CURRENT.remove();
    } else {
      CURRENT.set(previous);
    }
    emit(submission, service, name, spanId, parentId, start, Instant.now());
  }

  static String rootId(UUID submission) {
    return submission.toString().replace("-", "").substring(0, 16);
  }

  private static String nanos(Instant instant) {
    return Long.toString(instant.getEpochSecond() * 1_000_000_000L + instant.getNano());
  }

  private static void emit(
      UUID submission,
      String service,
      String name,
      String id,
      String parent,
      Instant start,
      Instant end) {
    if (ENDPOINT == null || ENDPOINT.isBlank() || !IN_FLIGHT.tryAcquire()) {
      return;
    }
    try {
      var request =
          HttpRequest.newBuilder(URI.create(ENDPOINT))
              .timeout(Duration.ofSeconds(3))
              .header("Content-Type", "application/json")
              .POST(
                  HttpRequest.BodyPublishers.ofString(
                      payload(submission, service, name, id, parent, start, end)))
              .build();
      HTTP.sendAsync(request, HttpResponse.BodyHandlers.discarding())
          .whenComplete((response, error) -> IN_FLIGHT.release());
    } catch (RuntimeException error) {
      IN_FLIGHT.release(); // telemetry must never change a grading result
    }
  }

  // Seen by the unit test as well as the HTTP exporter.
  static String payload(
      UUID submission,
      String service,
      String name,
      String id,
      String parent,
      Instant start,
      Instant end) {
    var span = new java.util.LinkedHashMap<String, Object>();
    span.put("traceId", submission.toString().replace("-", ""));
    span.put("spanId", id);
    if (!parent.isEmpty()) {
      span.put("parentSpanId", parent);
    }
    span.put("name", name);
    span.put("kind", 1);
    span.put("startTimeUnixNano", nanos(start));
    span.put("endTimeUnixNano", nanos(end.isBefore(start) ? start : end));
    span.put("attributes", List.of(attribute("submission_id", submission.toString())));
    var payload =
        Map.of(
            "resourceSpans",
            List.of(
                Map.of(
                    "resource", Map.of("attributes", List.of(attribute("service.name", service))),
                    "scopeSpans", List.of(Map.of("spans", List.of(span))))));
    return JSON.writeValueAsString(payload);
  }

  private static Map<String, Object> attribute(String key, String value) {
    return Map.of("key", key, "value", Map.of("stringValue", value));
  }
}
