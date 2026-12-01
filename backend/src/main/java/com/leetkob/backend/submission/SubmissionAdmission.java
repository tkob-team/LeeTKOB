package com.leetkob.backend.submission;

import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ProblemType;
import com.leetkob.backend.problem.RetryAfterException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Decides whether a submission can be admitted and creates its grading job. */
@Service
class SubmissionAdmission {

  record Receipt(SubmissionRepository.Stored submission, boolean replayed) {}

  private static final Logger LOG = LoggerFactory.getLogger(SubmissionAdmission.class);
  private static final int SUBMISSIONS_PER_MINUTE = 5;
  private static final Duration RATE_WINDOW = Duration.ofMinutes(1);

  private final SubmissionRepository repository;

  SubmissionAdmission(SubmissionRepository repository) {
    this.repository = repository;
  }

  @Transactional
  Receipt submit(
      UUID studentId, SubmissionRepository.Lab lab, String key, String code, Instant receivedAt) {
    // The key is student-wide. Serialize admission for this student across tabs and API processes.
    repository.lockStudent(studentId);
    var existing = repository.find(studentId, key);
    if (existing.isPresent()) {
      return replayOrReject(existing.get(), lab.id(), code);
    }
    if (receivedAt.isBefore(lab.opensAt())) {
      throw new ApiException(ProblemType.LAB_NOT_OPEN, "The lab is not open for submissions yet.");
    }
    if (!receivedAt.isBefore(lab.dueAt())) {
      throw new ApiException(ProblemType.LAB_CLOSED, "The deadline for this lab has passed.");
    }
    checkRateLimit(studentId, lab.id(), receivedAt);
    if (repository.hasPendingJob(studentId, lab.id())) {
      throw new RetryAfterException(
          ProblemType.SUBMISSION_PENDING, "The previous submission is still being graded.", 1);
    }

    var created =
        new SubmissionRepository.Stored(
            UUID.randomUUID(),
            lab.id(),
            studentId,
            code,
            code.getBytes(StandardCharsets.UTF_8).length,
            receivedAt.truncatedTo(ChronoUnit.MILLIS));
    try {
      if (repository.insertIfAbsent(created, key)) {
        return new Receipt(created, false);
      }
    } catch (RuntimeException error) {
      LOG.atError()
          .addKeyValue("event", "submission_insert_failed")
          .addKeyValue("submission_id", created.id())
          .addKeyValue("error_type", error.getClass().getSimpleName())
          .log("Submission could not be stored");
      throw error;
    }
    return replayOrReject(repository.find(studentId, key).orElseThrow(), lab.id(), code);
  }

  private void checkRateLimit(UUID studentId, UUID labId, Instant receivedAt) {
    // Include later receipts already admitted if two requests were processed out of receipt order.
    var oldest = repository.oldestOfLatestSubmissions(studentId, labId, SUBMISSIONS_PER_MINUTE);
    if (oldest.isEmpty()) {
      return;
    }
    var delay = Duration.between(receivedAt, oldest.get().plus(RATE_WINDOW));
    if (delay.isPositive()) {
      long seconds = delay.getSeconds() + (delay.getNano() == 0 ? 0 : 1);
      throw new RetryAfterException(
          ProblemType.SUBMISSION_RATE_LIMIT,
          "At most five submissions per minute are accepted for this lab.",
          seconds);
    }
  }

  private static Receipt replayOrReject(SubmissionRepository.Stored stored, UUID lab, String code) {
    if (!stored.labId().equals(lab) || !stored.code().equals(code)) {
      throw new ApiException(
          ProblemType.IDEMPOTENCY_KEY_REUSED,
          "This Idempotency-Key was already used with a different lab or code.");
    }
    return new Receipt(stored, true);
  }
}
