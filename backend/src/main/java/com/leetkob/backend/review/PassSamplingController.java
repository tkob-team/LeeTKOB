package com.leetkob.backend.review;

import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ProblemType;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** {@code POST /labs/{labId}/review-sample}, as specified in the human-gate contract. */
@RestController
class PassSamplingController {

  private final PassSamplingRepository repository;

  PassSamplingController(PassSamplingRepository repository) {
    this.repository = repository;
  }

  @PostMapping("/labs/{labId}/review-sample")
  @Transactional
  ResponseEntity<Map<String, Object>> sample(
      @PathVariable String labId, @AuthenticationPrincipal Jwt jwt) {
    UUID ta = requireTa(jwt);
    UUID lab = parseUuid(labId);
    PassSamplingRepository.Lab found =
        repository
            .labForTa(lab, ta)
            .orElseThrow(() -> new ApiException(ProblemType.LAB_NOT_FOUND, "Lab not found."));
    if (found.sampledAt() == null) {
      if (Instant.now().isBefore(found.dueAt()) || repository.hasIncompleteCountedResults(lab)) {
        throw new ApiException(
            ProblemType.REVIEW_NOT_READY,
            "The deadline must pass and every counted submission must finish checking.");
      }
      repository.samplePasses(lab);
      repository.markSampled(lab);
    }
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(Map.of("labId", lab, "sampledPasses", repository.sampledCount(lab)));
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
      throw new ApiException(ProblemType.FORBIDDEN_ROLE, "Only a TA can prepare a review sample.");
    }
    return id;
  }

  private static UUID parseUuid(String value) {
    try {
      UUID parsed = UUID.fromString(value);
      if (parsed.toString().equalsIgnoreCase(value)) {
        return parsed;
      }
    } catch (IllegalArgumentException ignored) {
      // Report every malformed identifier through the same contract error.
    }
    throw new ApiException(ProblemType.INVALID_REQUEST, "labId must be a UUID.");
  }
}
