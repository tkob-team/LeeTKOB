package com.leetkob.backend.problem;

/** Character rules shared by every endpoint that stores text. */
public final class TextRules {

  private TextRules() {}

  /**
   * Returns true when the text holds U+0000, which PostgreSQL cannot store, or another control
   * character other than tab, line feed and carriage return.
   */
  public static boolean hasControlCharacter(String text) {
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c < 0x20 && c != '\t' && c != '\n' && c != '\r') {
        return true;
      }
    }
    return false;
  }
}
