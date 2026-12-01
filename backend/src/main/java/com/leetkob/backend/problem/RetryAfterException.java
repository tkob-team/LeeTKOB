package com.leetkob.backend.problem;

/** An API problem that tells the client how many seconds to wait before retrying. */
public class RetryAfterException extends ApiException {

  private final long seconds;

  /** Creates a problem with a delay in whole seconds. */
  public RetryAfterException(ProblemType type, String detail, long seconds) {
    super(type, detail);
    this.seconds = seconds;
  }

  /** Returns the delay for the Retry-After header. */
  public long seconds() {
    return seconds;
  }
}
