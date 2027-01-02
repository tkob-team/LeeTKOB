package com.leetkob.backend.auth;

import java.nio.charset.StandardCharsets;

/** What a person may choose as a password (docs/contract/passwords.md). */
final class PasswordRules {

  static final int MIN_CHARS = 8;

  private PasswordRules() {}

  /** Returns {@code value}, or throws a 400 that names {@code field}. */
  static String check(String field, String value) {
    if (value.codePointCount(0, value.length()) < MIN_CHARS || value.isBlank()) {
      throw JsonRequest.invalid(field, "Must be at least " + MIN_CHARS + " characters.");
    }
    if (value.getBytes(StandardCharsets.UTF_8).length > AuthController.MAX_PASSWORD_BYTES) {
      throw JsonRequest.invalid(
          field, "Must be at most " + AuthController.MAX_PASSWORD_BYTES + " bytes in UTF-8.");
    }
    // A password field cannot hold a line break or tab either, so nobody could type it again.
    if (value.codePoints().anyMatch(Character::isISOControl)) {
      throw JsonRequest.invalid(field, "Must not contain control characters.");
    }
    return value;
  }
}
