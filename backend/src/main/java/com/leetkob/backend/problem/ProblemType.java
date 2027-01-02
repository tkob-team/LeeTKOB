package com.leetkob.backend.problem;

/** Error types of the API, each with a stable URN, status and title (RFC 9457). */
public enum ProblemType {
  IDEMPOTENCY_KEY_REQUIRED("idempotency-key-required", 400, "Idempotency-Key header is required"),
  INVALID_REQUEST("invalid-request", 400, "Invalid request"),
  UNAUTHENTICATED("unauthenticated", 401, "Authentication is required"),
  INVALID_CREDENTIALS("invalid-credentials", 401, "Email or password is incorrect"),
  FORBIDDEN_ROLE("forbidden-role", 403, "Role is not allowed to submit"),
  PASSWORD_CHANGE_REQUIRED("password-change-required", 403, "Password change is required"),
  USER_NOT_FOUND("user-not-found", 404, "User not found"),
  LAB_NOT_FOUND("lab-not-found", 404, "Lab not found"),
  SUBMISSION_NOT_FOUND("submission-not-found", 404, "Submission not found"),
  FINDING_NOT_FOUND("finding-not-found", 404, "Finding not found"),
  CONSTRAINT_NOT_FOUND("constraint-not-found", 404, "Constraint not found"),
  CONSTRAINT_EDIT_NOT_ALLOWED("constraint-edit-not-allowed", 409, "Constraint edit is not allowed"),
  CLASS_NOT_FOUND("class-not-found", 404, "Class not found"),
  CLASS_ACCESS_DENIED("class-access-denied", 403, "Class action is not allowed"),
  METHOD_NOT_ALLOWED("method-not-allowed", 405, "Method not allowed"),
  LAB_NOT_OPEN("lab-not-open", 409, "Lab is not open yet"),
  LAB_CLOSED("lab-closed", 409, "Lab is closed"),
  LAB_NOT_ENDED("lab-not-ended", 409, "Lab deadline has not passed"),
  REVIEW_NOT_READY("review-not-ready", 409, "Review sample is not ready"),
  REVIEW_INCOMPLETE("review-incomplete", 409, "Review gate is incomplete"),
  LAB_ALREADY_PUBLISHED("lab-already-published", 409, "Lab is already published"),
  LAB_NOT_PUBLISHED("lab-not-published", 409, "Lab is not published"),
  APPEAL_WINDOW_CLOSED("appeal-window-closed", 409, "Appeal window is closed"),
  APPEAL_ALREADY_EXISTS("appeal-already-exists", 409, "Deduction already appealed"),
  APPEAL_ALREADY_RESOLVED("appeal-already-resolved", 409, "Appeal is already resolved"),
  APPEAL_NOT_FOUND("appeal-not-found", 404, "Appeal not found"),
  MEMBER_HAS_SUBMISSIONS("member-has-submissions", 409, "Student has submissions in this class"),
  EMAIL_ALREADY_EXISTS("email-already-exists", 409, "Email already has an account"),
  CODE_TOO_LARGE("code-too-large", 413, "Code is too large"),
  UNSUPPORTED_MEDIA_TYPE("unsupported-media-type", 415, "Unsupported media type"),
  IDEMPOTENCY_KEY_REUSED(
      "idempotency-key-reused", 422, "Idempotency-Key was used for another request"),
  TOO_MANY_ATTEMPTS("too-many-attempts", 429, "Too many sign-in attempts"),
  SUBMISSION_PENDING("submission-pending", 429, "Previous submission is still pending"),
  SUBMISSION_RATE_LIMIT("submission-rate-limit", 429, "Submission rate limit reached"),
  LAB_RATE_LIMIT("lab-rate-limit", 429, "Lab creation rate limit reached"),
  SUBMISSION_STREAM_BUSY("submission-stream-busy", 503, "Submission stream is busy"),
  INTERNAL_ERROR("internal-error", 500, "Internal error");

  private final String urn;
  private final int status;
  private final String title;

  ProblemType(String name, int status, String title) {
    this.urn = "urn:leetkob:problem:" + name;
    this.status = status;
    this.title = title;
  }

  /** Returns the stable type URN. */
  public String urn() {
    return urn;
  }

  /** Returns the HTTP status code. */
  public int status() {
    return status;
  }

  /** Returns the human-readable title. */
  public String title() {
    return title;
  }
}
