package com.leetkob.backend.review;

import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ProblemType;
import com.leetkob.backend.problem.TextRules;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/** Human review and publication interfaces from docs/contract/human-gate.md. */
@RestController
class HumanGateController {

  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  record ReviewRequest(
      String decision,
      String finalVerdict,
      List<HumanGateRepository.Evidence> evidence,
      String reason) {}

  private final HumanGateRepository repository;
  private final JsonMapper json;

  HumanGateController(HumanGateRepository repository, JsonMapper json) {
    this.repository = repository;
    this.json = json;
  }

  @PutMapping("/labs/{labId}/findings/{submissionId}/{constraintCode}/review")
  @Transactional
  ResponseEntity<Map<String, Object>> review(
      @PathVariable String labId,
      @PathVariable String submissionId,
      @PathVariable String constraintCode,
      @RequestBody ReviewRequest request,
      @AuthenticationPrincipal Jwt jwt) {
    UUID ta = requireTa(jwt);
    UUID lab = parseUuid(labId, "labId");
    UUID submission = parseUuid(submissionId, "submissionId");
    HumanGateRepository.Lab found = requireLab(lab, ta);
    if (found.publishedAt() != null) {
      throw new ApiException(
          ProblemType.LAB_ALREADY_PUBLISHED, "Review decisions are closed after publication.");
    }
    HumanGateRepository.Finding finding =
        repository
            .countedFinding(lab, submission, constraintCode)
            .orElseThrow(() ->
                new ApiException(
                    ProblemType.FINDING_NOT_FOUND, "The counted finding does not exist."));
    validateReview(request, finding.proposedVerdict());
    UUID id = UUID.randomUUID();
    Instant reviewedAt = Instant.now();
    List<HumanGateRepository.Evidence> evidence =
        request.evidence() == null ? List.of() : List.copyOf(request.evidence());
    String trimmedReason = request.reason().trim();
    HumanGateRepository.ReviewEvent event =
        new HumanGateRepository.ReviewEvent(
            id,
            submission,
            constraintCode,
            ta,
            request.decision(),
            finding.proposedVerdict(),
            request.finalVerdict(),
            evidence,
            trimmedReason,
            reviewedAt);
    repository.appendReview(event, json.writeValueAsString(evidence));
    return noStore(
        Map.of(
            "id", id,
            "submissionId", submission,
            "constraintCode", constraintCode,
            "reviewerId", ta,
            "decision", request.decision(),
            "proposedVerdict", finding.proposedVerdict(),
            "finalVerdict", request.finalVerdict(),
            "evidence", evidence,
            "reason", trimmedReason,
            "reviewedAt", TIME.format(reviewedAt)));
  }

  @PostMapping("/labs/{labId}/publish")
  @Transactional
  ResponseEntity<Map<String, Object>> publish(
      @PathVariable String labId, @AuthenticationPrincipal Jwt jwt) {
    UUID ta = requireTa(jwt);
    UUID lab = parseUuid(labId, "labId");
    HumanGateRepository.Lab found = requireLab(lab, ta);
    if (found.publishedAt() != null) {
      return noStore(Map.of("labId", lab, "publishedAt", TIME.format(found.publishedAt())));
    }
    if (Instant.now().isBefore(found.dueAt())) {
      throw new ApiException(ProblemType.LAB_NOT_ENDED, "The lab deadline has not passed.");
    }
    int pending = repository.pendingReviews(lab);
    if (found.sampledAt() == null) {
      throw new ApiException(
          ProblemType.REVIEW_INCOMPLETE,
          "Pass sampling must complete before publication.",
          Map.of("pendingReviews", Math.max(1, pending)));
    }
    if (pending > 0) {
      throw new ApiException(
          ProblemType.REVIEW_INCOMPLETE,
          "Every queued finding needs a TA decision.",
          Map.of("pendingReviews", pending));
    }
    return noStore(Map.of("labId", lab, "publishedAt", TIME.format(repository.publish(lab, ta))));
  }

  private HumanGateRepository.Lab requireLab(UUID lab, UUID ta) {
    return repository
        .labForTa(lab, ta)
        .orElseThrow(() -> new ApiException(ProblemType.LAB_NOT_FOUND, "Lab not found."));
  }

  private UUID requireTa(Jwt jwt) {
    UUID id = UUID.fromString(jwt.getSubject());
    String role =
        repository
            .role(id)
            .orElseThrow(() ->
                new ApiException(ProblemType.UNAUTHENTICATED, "The token's user does not exist."));
    if (!role.equals(jwt.getClaimAsString("role"))) {
      throw new ApiException(ProblemType.UNAUTHENTICATED, "The user's role has changed.");
    }
    if (!"TA".equals(role)) {
      throw new ApiException(ProblemType.FORBIDDEN_ROLE, "Only a TA can review a lab.");
    }
    return id;
  }

  private static UUID parseUuid(String value, String field) {
    try {
      UUID parsed = UUID.fromString(value);
      if (parsed.toString().equalsIgnoreCase(value)) {
        return parsed;
      }
    } catch (IllegalArgumentException ignored) {
      // Report every malformed identifier through the same contract error.
    }
    throw new ApiException(ProblemType.INVALID_REQUEST, field + " must be a UUID.");
  }

  static final int MAX_REASON = 2000;
  static final int MAX_EVIDENCE_ITEMS = 20;
  static final int MAX_EVIDENCE_TEXT = 2000;

  private static void validateReview(ReviewRequest request, String proposed) {
    if (request == null
        || request.decision() == null
        || request.finalVerdict() == null
        || request.reason() == null
        || request.reason().isBlank()
        || !List.of("accept", "reject", "change").contains(request.decision())
        || !List.of("pass", "violation").contains(request.finalVerdict())) {
      throw new ApiException(ProblemType.INVALID_REQUEST, "The review decision is invalid.");
    }
    if (request.reason().length() > MAX_REASON || TextRules.hasControlCharacter(request.reason())) {
      throw new ApiException(
          ProblemType.INVALID_REQUEST,
          "The reason must be at most " + MAX_REASON + " characters of text.");
    }
    if (request.evidence() != null && request.evidence().size() > MAX_EVIDENCE_ITEMS) {
      throw new ApiException(
          ProblemType.INVALID_REQUEST,
          "At most " + MAX_EVIDENCE_ITEMS + " evidence lines are allowed.");
    }
    if ("accept".equals(request.decision())
        && ("unsure".equals(proposed) || !proposed.equals(request.finalVerdict()))) {
      throw new ApiException(
          ProblemType.INVALID_REQUEST, "An unsure verdict must become pass or violation.");
    }
    if ("reject".equals(request.decision())
        && ("unsure".equals(proposed) || proposed.equals(request.finalVerdict()))) {
      throw new ApiException(
          ProblemType.INVALID_REQUEST,
          "Rejecting requires a concrete proposal and flips it to the opposite verdict.");
    }
    if (request.evidence() != null) {
      for (HumanGateRepository.Evidence item : request.evidence()) {
        if (item == null || item.line() == null || item.line() < 1 || item.text() == null) {
          throw new ApiException(
              ProblemType.INVALID_REQUEST,
              "Each evidence item must have line >= 1 and non-null text.");
        }
        if (item.text().length() > MAX_EVIDENCE_TEXT
            || TextRules.hasControlCharacter(item.text())) {
          throw new ApiException(
              ProblemType.INVALID_REQUEST,
              "Each evidence text must be at most " + MAX_EVIDENCE_TEXT + " characters of text.");
        }
      }
    }
    if ("violation".equals(request.finalVerdict())
        && (request.evidence() == null || request.evidence().isEmpty())) {
      throw new ApiException(
          ProblemType.INVALID_REQUEST, "A violation requires at least one evidence line.");
    }
  }

  private static ResponseEntity<Map<String, Object>> noStore(Map<String, Object> body) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
  }
}
