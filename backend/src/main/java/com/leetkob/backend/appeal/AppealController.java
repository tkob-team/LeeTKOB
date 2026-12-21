package com.leetkob.backend.appeal;

import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ProblemType;
import com.leetkob.backend.problem.TextRules;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Published per-deduction appeals with current membership and immutable decisions. */
@RestController
@Transactional
class AppealController {

  record CreateRequest(String reason) {}

  record ResolveRequest(String decision, String reason) {}

  private final AppealRepository repository;

  AppealController(AppealRepository repository) {
    this.repository = repository;
  }

  @GetMapping("/labs/{labId}/submissions/{submissionId}/appeals")
  ResponseEntity<List<AppealRepository.Appeal>> studentList(
      @PathVariable String labId,
      @PathVariable String submissionId,
      @AuthenticationPrincipal Jwt jwt) {
    UUID student = actor(jwt, "STUDENT");
    UUID lab = uuid(labId);
    UUID submission = uuid(submissionId);
    AppealRepository.Lab found = lab(lab, student, false);
    owns(lab, submission, student);
    published(found);
    return response(200, repository.list(lab, submission));
  }

  @PostMapping("/labs/{labId}/submissions/{submissionId}/appeals/{constraintCode}")
  ResponseEntity<AppealRepository.Appeal> create(
      @PathVariable String labId,
      @PathVariable String submissionId,
      @PathVariable String constraintCode,
      @RequestBody CreateRequest request,
      @AuthenticationPrincipal Jwt jwt) {
    UUID student = actor(jwt, "STUDENT");
    UUID lab = uuid(labId);
    UUID submission = uuid(submissionId);
    AppealRepository.Lab found = lab(lab, student, false);
    owns(lab, submission, student);
    published(found);
    if (!repository.windowOpen(lab)) {
      throw new ApiException(
          ProblemType.APPEAL_WINDOW_CLOSED, "The seven-day appeal window has closed.");
    }
    if (repository.exists(submission, constraintCode)) {
      throw new ApiException(
          ProblemType.APPEAL_ALREADY_EXISTS, "This deduction has already been appealed.");
    }
    if (!repository.hasDeduction(lab, submission, constraintCode)) {
      throw new ApiException(
          ProblemType.FINDING_NOT_FOUND, "The published deduction does not exist.");
    }
    String reason = reason(request == null ? null : request.reason());
    UUID id = UUID.randomUUID();
    if (!repository.create(id, lab, submission, constraintCode, student, reason)) {
      throw new ApiException(
          ProblemType.APPEAL_WINDOW_CLOSED, "The seven-day appeal window has closed.");
    }
    return response(
        201,
        repository.list(lab, submission).stream()
            .filter(a -> a.id().equals(id))
            .findFirst()
            .orElseThrow());
  }

  @GetMapping("/labs/{labId}/appeals")
  ResponseEntity<List<AppealRepository.Appeal>> taList(
      @PathVariable String labId, @AuthenticationPrincipal Jwt jwt) {
    UUID ta = actor(jwt, "TA");
    UUID lab = uuid(labId);
    published(lab(lab, ta, true));
    return response(200, repository.list(lab, null));
  }

  @PostMapping("/labs/{labId}/appeals/{appealId}/resolution")
  ResponseEntity<AppealRepository.Appeal> resolve(
      @PathVariable String labId,
      @PathVariable String appealId,
      @RequestBody ResolveRequest request,
      @AuthenticationPrincipal Jwt jwt) {
    UUID ta = actor(jwt, "TA");
    UUID lab = uuid(labId);
    UUID appeal = uuid(appealId);
    published(lab(lab, ta, true));
    AppealRepository.Appeal found =
        repository.list(lab, null).stream()
            .filter(a -> a.id().equals(appeal))
            .findFirst()
            .orElseThrow(() -> new ApiException(ProblemType.APPEAL_NOT_FOUND, "Appeal not found."));
    if (!"pending".equals(found.status())) {
      throw new ApiException(
          ProblemType.APPEAL_ALREADY_RESOLVED, "A resolved appeal cannot be reopened.");
    }
    if (request == null
        || request.decision() == null
        || !List.of("accept", "reject").contains(request.decision())) {
      throw new ApiException(ProblemType.INVALID_REQUEST, "Choose accept or reject.");
    }
    repository.resolve(appeal, ta, request.decision(), reason(request.reason()));
    return response(
        200,
        repository.list(lab, null).stream()
            .filter(a -> a.id().equals(appeal))
            .findFirst()
            .orElseThrow());
  }

  private UUID actor(Jwt jwt, String requiredRole) {
    UUID id = uuid(jwt.getSubject());
    String role =
        repository
            .role(id)
            .orElseThrow(() ->
                new ApiException(ProblemType.UNAUTHENTICATED, "The token's user does not exist."));
    if (!role.equals(jwt.getClaimAsString("role"))) {
      throw new ApiException(ProblemType.UNAUTHENTICATED, "The user's role has changed.");
    }
    if (!requiredRole.equals(role)) {
      throw new ApiException(
          ProblemType.FORBIDDEN_ROLE, "This role cannot perform the appeal action.");
    }
    return id;
  }

  private AppealRepository.Lab lab(UUID lab, UUID actor, boolean ta) {
    return repository
        .lab(lab, actor, ta)
        .orElseThrow(() -> new ApiException(ProblemType.LAB_NOT_FOUND, "Lab not found."));
  }

  private void owns(UUID lab, UUID submission, UUID student) {
    if (!repository.ownsCounted(lab, submission, student)) {
      throw new ApiException(ProblemType.SUBMISSION_NOT_FOUND, "Submission not found.");
    }
  }

  private static void published(AppealRepository.Lab lab) {
    if (lab.publishedAt() == null) {
      throw new ApiException(ProblemType.LAB_NOT_PUBLISHED, "Appeals open only after publication.");
    }
  }

  private static String reason(String value) {
    if (value == null
        || value.isBlank()
        || value.length() > 2000
        || TextRules.hasControlCharacter(value)) {
      throw new ApiException(
          ProblemType.INVALID_REQUEST, "A reason of 1 to 2000 characters is required.");
    }
    return value.trim();
  }

  private static UUID uuid(String value) {
    try {
      UUID id = UUID.fromString(value);
      if (id.toString().equalsIgnoreCase(value)) {
        return id;
      }
    } catch (IllegalArgumentException ignored) {
      // Canonical UUIDs only, as in the other lab routes.
    }
    throw new ApiException(ProblemType.INVALID_REQUEST, "The identifier must be a UUID.");
  }

  private static <T> ResponseEntity<T> response(int status, T body) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(body);
  }
}
