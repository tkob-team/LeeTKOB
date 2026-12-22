package com.leetkob.backend.submission;

import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ProblemType;
import com.leetkob.backend.problem.Problems;
import com.leetkob.backend.telemetry.SubmissionSpan;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** {@code POST /labs/{labId}/submissions}, as specified in docs/contract. */
@RestController
class SubmissionController {

  private static final Logger LOG = LoggerFactory.getLogger(SubmissionController.class);
  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private final SubmissionRepository repository;
  private final SubmissionAdmission admission;
  private final SubmissionRequestParser parser;
  private final Problems problems;

  private final SubmissionEvents events;

  SubmissionController(
      SubmissionRepository repository,
      SubmissionAdmission admission,
      SubmissionRequestParser parser,
      Problems problems,
      SubmissionEvents events) {
    this.repository = repository;
    this.admission = admission;
    this.parser = parser;
    this.problems = problems;
    this.events = events;
  }

  @PostMapping("/labs/{labId}/submissions")
  ResponseEntity<byte[]> submit(
      @PathVariable String labId, HttpServletRequest request, @AuthenticationPrincipal Jwt jwt)
      throws IOException {
    UUID studentId = requireStudent(jwt); // steps 1 and 2
    parser.checkContentType(request); // step 3
    String key = parser.idempotencyKey(request); // step 4
    UUID lab = parser.labId(labId); // step 5
    SubmissionRepository.Lab found =
        repository
            .findLabForMember(lab, studentId)
            .orElseThrow(() -> new ApiException(ProblemType.LAB_NOT_FOUND, "Lab not found."));
    String code = parser.code(request); // step 6

    var receipt =
        admission.submit(studentId, found, key, code, RequestReceivedAtFilter.receivedAt(request));
    if (!receipt.replayed()) {
      SubmissionSpan.accepted(
          receipt.submission().id(), RequestReceivedAtFilter.receivedAt(request));
    }
    return json(receipt.replayed() ? 200 : 201, receipt.submission(), receipt.replayed());
  }

  @GetMapping("/student/labs")
  ResponseEntity<List<SubmissionRepository.StudentLab>> labs(@AuthenticationPrincipal Jwt jwt) {
    var labs = repository.labsForStudent(requireStudent(jwt));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(labs);
  }

  @GetMapping("/labs/{labId}/submissions/{submissionId}")
  ResponseEntity<SubmissionRepository.Status> status(
      @PathVariable String labId,
      @PathVariable String submissionId,
      @AuthenticationPrincipal Jwt jwt) {
    UUID studentId = requireStudent(jwt);
    UUID lab = parser.labId(labId);
    UUID submission = parseSubmissionId(submissionId);
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(findStatus(lab, submission, studentId));
  }

  @GetMapping(
      value = "/labs/{labId}/submissions/{submissionId}/events",
      produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  ResponseEntity<SseEmitter> events(
      @PathVariable String labId,
      @PathVariable String submissionId,
      @AuthenticationPrincipal Jwt jwt) {
    UUID studentId = requireStudent(jwt);
    UUID lab = parser.labId(labId);
    UUID submission = parseSubmissionId(submissionId);
    var initial = findStatus(lab, submission, studentId);
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .header("X-Accel-Buffering", "no")
        .body(events.open(lab, submission, studentId, initial, jwt.getExpiresAt()));
  }

  private SubmissionRepository.Status findStatus(UUID lab, UUID submission, UUID student) {
    return repository
        .status(lab, submission, student)
        .orElseThrow(
            () -> new ApiException(ProblemType.SUBMISSION_NOT_FOUND, "Submission not found."));
  }

  private UUID requireStudent(Jwt jwt) {
    UUID studentId = UUID.fromString(jwt.getSubject());
    if (!repository.userExists(studentId)) {
      throw new ApiException(ProblemType.UNAUTHENTICATED, "The token's user does not exist.");
    }
    if (!"STUDENT".equals(jwt.getClaimAsString("role"))) {
      throw new ApiException(ProblemType.FORBIDDEN_ROLE, "Only students can submit.");
    }
    return studentId;
  }

  private static UUID parseSubmissionId(String value) {
    try {
      UUID parsed = UUID.fromString(value);
      if (parsed.toString().equalsIgnoreCase(value)) {
        return parsed;
      }
    } catch (IllegalArgumentException ignored) {
      // A malformed identifier gets the same problem response as a shortened UUID.
    }
    throw new ApiException(ProblemType.INVALID_REQUEST, "submissionId must be a UUID.");
  }

  private ResponseEntity<byte[]> json(
      int status, SubmissionRepository.Stored submission, boolean replay) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", submission.id());
    body.put("labId", submission.labId());
    body.put("studentId", submission.studentId());
    body.put("status", "queued");
    body.put("submittedAt", TIME.format(submission.submittedAt()));
    body.put("sizeBytes", submission.sizeBytes());
    ResponseEntity.BodyBuilder builder =
        ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON);
    LOG.atInfo()
        .addKeyValue("event", replay ? "submission_replayed" : "submission_queued")
        .addKeyValue("submission_id", submission.id())
        .log("Submission receipt");
    if (replay) {
      builder.header("Idempotency-Replayed", "true");
    }
    return builder.body(problems.write(body));
  }
}
