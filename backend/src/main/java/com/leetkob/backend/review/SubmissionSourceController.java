package com.leetkob.backend.review;

import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ProblemType;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /labs/{labId}/submissions/{submissionId}/source}, as specified in
 * docs/contract/get-submission-source.md: the whole source of a submission, for the TAs of the
 * lab's class.
 */
@RestController
class SubmissionSourceController {

  private final ReviewQueueRepository repository;

  SubmissionSourceController(ReviewQueueRepository repository) {
    this.repository = repository;
  }

  @GetMapping("/labs/{labId}/submissions/{submissionId}/source")
  ResponseEntity<Map<String, Object>> source(
      @PathVariable String labId,
      @PathVariable String submissionId,
      @AuthenticationPrincipal Jwt jwt) {
    UUID ta = requireTa(jwt);
    UUID lab = parseUuid(labId, "labId");
    UUID submission = parseUuid(submissionId, "submissionId");
    repository
        .labForTa(lab, ta)
        .orElseThrow(() -> new ApiException(ProblemType.LAB_NOT_FOUND, "Lab not found."));
    String source =
        repository
            .sourceOf(lab, submission)
            .orElseThrow(
                () -> new ApiException(ProblemType.SUBMISSION_NOT_FOUND, "Submission not found."));
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("language", "cpp");
    body.put("source", source);
    body.put("lineCount", lineCount(source));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
  }

  /** Line feeds, plus one when the text does not end with one; an empty text has 0 lines. */
  static int lineCount(String source) {
    if (source.isEmpty()) {
      return 0;
    }
    int lines = (int) source.chars().filter(c -> c == '\n').count();
    return source.endsWith("\n") ? lines : lines + 1;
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
      throw new ApiException(
          ProblemType.FORBIDDEN_ROLE,
          "Only a TA of the lab's class can read a submission's source.");
    }
    return id;
  }

  private static UUID parseUuid(String value, String name) {
    try {
      UUID parsed = UUID.fromString(value);
      if (parsed.toString().equalsIgnoreCase(value)) {
        return parsed;
      }
    } catch (IllegalArgumentException ignored) {
      // A malformed identifier gets the same problem response as a shortened UUID.
    }
    throw new ApiException(ProblemType.INVALID_REQUEST, name + " must be a UUID.");
  }
}
