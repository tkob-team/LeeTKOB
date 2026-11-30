package com.leetkob.backend.problem;

import java.util.List;
import java.util.Map;

/** A failure the API reports to the client as an RFC 9457 problem. */
public class ApiException extends RuntimeException {

  /** One invalid field and why. */
  public record FieldError(String field, String detail) {}

  private final transient ProblemType type;
  private final transient List<FieldError> errors;
  private final transient Map<String, Object> extensions;

  /** Creates an exception without field details. */
  public ApiException(ProblemType type, String detail) {
    this(type, detail, List.of(), Map.of());
  }

  /** Creates an exception with field details. */
  public ApiException(ProblemType type, String detail, List<FieldError> errors) {
    this(type, detail, errors, Map.of());
  }

  /** Creates an exception with RFC 9457 extension members. */
  public ApiException(ProblemType type, String detail, Map<String, Object> extensions) {
    this(type, detail, List.of(), extensions);
  }

  /** Creates an exception with field details and RFC 9457 extension members. */
  public ApiException(
      ProblemType type, String detail, List<FieldError> errors, Map<String, Object> extensions) {
    super(detail);
    this.type = type;
    this.errors = errors;
    this.extensions = extensions;
  }

  /** Returns the problem type. */
  public ProblemType type() {
    return type;
  }

  /** Returns the invalid fields, possibly empty. */
  public List<FieldError> errors() {
    return errors;
  }

  /** Returns additional RFC 9457 extension members, possibly empty. */
  public Map<String, Object> extensions() {
    return extensions;
  }
}
