package com.leetkob.backend.lab;

import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ProblemType;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

/** Edits the constraints of a lab by the rules of FAQ-07 (docs/contract/constraint-edits.md). */
@RestController
@Transactional
class ConstraintController {

  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private final ConstraintRepository repository;
  private final LabRepository labs;
  private final LabRequestParser parser;
  private final Clock clock;

  ConstraintController(
      ConstraintRepository repository, LabRepository labs, LabRequestParser parser, Clock clock) {
    this.repository = repository;
    this.labs = labs;
    this.parser = parser;
    this.clock = clock;
  }

  @PostMapping("/labs/{labId}/constraints")
  ResponseEntity<LabRequestParser.Constraint> add(
      @PathVariable String labId, @AuthenticationPrincipal Jwt jwt, HttpServletRequest request)
      throws IOException {
    UUID ta = requireRole(jwt, "TA");
    UUID lab = uuid(labId);
    ConstraintRepository.Lab found = editable(lab, ta);
    if (opened(found)) {
      throw notAllowed("No constraint can be added once the lab accepts submissions.");
    }
    parser.checkContentType(request);
    LabRequestParser.Constraint added = parser.constraint(request, null);
    if (repository.find(lab, added.code()).isPresent()) {
      throw LabRequestParser.invalid("code", "Duplicate code " + added.code() + ".");
    }
    if (repository.count(lab) >= LabRequestParser.MAX_CONSTRAINTS) {
      throw LabRequestParser.invalid(
          "code", "A lab has at most " + LabRequestParser.MAX_CONSTRAINTS + " constraints.");
    }
    repository.add(lab, added, ta);
    return ResponseEntity.status(HttpStatus.CREATED)
        .cacheControl(CacheControl.noStore())
        .body(added);
  }

  @PutMapping("/labs/{labId}/constraints/{constraintCode}")
  ResponseEntity<LabRequestParser.Constraint> change(
      @PathVariable String labId,
      @PathVariable String constraintCode,
      @AuthenticationPrincipal Jwt jwt,
      HttpServletRequest request)
      throws IOException {
    UUID ta = requireRole(jwt, "TA");
    UUID lab = uuid(labId);
    ConstraintRepository.Lab found = editable(lab, ta);
    LabRequestParser.Constraint old = constraint(lab, constraintCode);
    parser.checkContentType(request);
    LabRequestParser.Constraint changed = parser.constraint(request, old.code());
    int compared = changed.deduction().compareTo(old.deduction());
    if (compared > 0 && opened(found)) {
      throw notAllowed("A deduction cannot be raised once the lab accepts submissions.");
    }
    if (compared != 0 || !changed.text().equals(old.text())) {
      repository.change(lab, old, changed, ta);
    }
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(changed);
  }

  @DeleteMapping("/labs/{labId}/constraints/{constraintCode}")
  ResponseEntity<Void> delete(
      @PathVariable String labId,
      @PathVariable String constraintCode,
      @AuthenticationPrincipal Jwt jwt) {
    UUID ta = requireRole(jwt, "TA");
    UUID lab = uuid(labId);
    editable(lab, ta);
    repository.delete(lab, constraint(lab, constraintCode), ta);
    return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
  }

  /** The TA sees every edit and who made it; a student the edits since the lab opened. */
  @GetMapping("/labs/{labId}/constraint-edits")
  ResponseEntity<List<Map<String, Object>>> edits(
      @PathVariable String labId, @AuthenticationPrincipal Jwt jwt) {
    UUID user = user(jwt);
    boolean ta = "TA".equals(jwt.getClaimAsString("role"));
    if (!ta && !"STUDENT".equals(jwt.getClaimAsString("role"))) {
      throw new ApiException(
          ProblemType.FORBIDDEN_ROLE, "Only a TA or a student of the lab's class can read this.");
    }
    LabRepository.Lab lab =
        labs.find(uuid(labId))
            .filter(l -> ta ? labs.isTaOf(l.classId(), user) : labs.isMemberOf(l.classId(), user))
            .orElseThrow(ConstraintController::labNotFound);
    if (!ta && clock.instant().isBefore(lab.opensAt())) {
      throw new ApiException(ProblemType.LAB_NOT_OPEN, "The lab is not open yet.");
    }
    List<Map<String, Object>> body =
        repository.edits(lab.id(), ta ? null : lab.opensAt()).stream()
            .map(edit -> view(edit, ta))
            .toList();
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
  }

  private static Map<String, Object> view(ConstraintRepository.Edit edit, boolean ta) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", edit.id());
    body.put("code", edit.code());
    body.put("action", edit.action());
    body.put("oldText", edit.oldText());
    body.put("oldDeduction", edit.oldDeduction());
    body.put("newText", edit.newText());
    body.put("newDeduction", edit.newDeduction());
    body.put("editedAt", TIME.format(edit.editedAt()));
    if (ta) {
      body.put("editorName", edit.editorName());
    }
    return body;
  }

  private ConstraintRepository.Lab editable(UUID lab, UUID ta) {
    ConstraintRepository.Lab found =
        repository.lock(lab, ta).orElseThrow(ConstraintController::labNotFound);
    if (found.publishedAt() != null) {
      throw new ApiException(
          ProblemType.LAB_ALREADY_PUBLISHED, "Constraints are closed after publication.");
    }
    return found;
  }

  private LabRequestParser.Constraint constraint(UUID lab, String code) {
    return repository
        .find(lab, code)
        .orElseThrow(() ->
            new ApiException(ProblemType.CONSTRAINT_NOT_FOUND, "The constraint does not exist."));
  }

  private boolean opened(ConstraintRepository.Lab lab) {
    Instant now = clock.instant();
    return !now.isBefore(lab.opensAt());
  }

  private UUID requireRole(Jwt jwt, String role) {
    UUID user = user(jwt);
    if (!role.equals(jwt.getClaimAsString("role"))) {
      throw new ApiException(
          ProblemType.FORBIDDEN_ROLE, "Only a TA of the lab's class can edit its constraints.");
    }
    return user;
  }

  private UUID user(Jwt jwt) {
    UUID id = UUID.fromString(jwt.getSubject());
    return labs.role(id)
        .filter(role -> role.equals(jwt.getClaimAsString("role")))
        .map(role -> id)
        .orElseThrow(() ->
            new ApiException(
                ProblemType.UNAUTHENTICATED, "The user does not exist or changed role."));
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
    throw LabRequestParser.invalid("labId", "Must be a UUID.");
  }

  private static ApiException labNotFound() {
    return new ApiException(ProblemType.LAB_NOT_FOUND, "Lab not found.");
  }

  private static ApiException notAllowed(String detail) {
    return new ApiException(ProblemType.CONSTRAINT_EDIT_NOT_ALLOWED, detail);
  }
}
