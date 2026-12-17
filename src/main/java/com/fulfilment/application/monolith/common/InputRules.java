package com.fulfilment.application.monolith.common;

import java.util.regex.Pattern;

/**
 * Small input checks shared by every resource.
 *
 * <p>They protect two things that the business rules do not: the database (values must fit their
 * columns, otherwise PostgreSQL rejects them with a 500) and the server log (user text is written
 * into log lines, so it must not be able to start a fake line).
 */
public final class InputRules {

  /** Letters, digits, dot, underscore and dash; 1 to 64 characters. Used for business unit codes. */
  public static final Pattern BUSINESS_UNIT_CODE = Pattern.compile("[A-Za-z0-9._-]{1,64}");

  private static final Pattern CONTROL_CHARACTERS = Pattern.compile("\\p{Cntrl}");

  private InputRules() {}

  /** True if the text contains a line break, tab or any other control character. */
  public static boolean hasControlCharacters(String value) {
    return value != null && CONTROL_CHARACTERS.matcher(value).find();
  }

  /**
   * Makes a user-supplied value safe to put in a log line: control characters (such as line breaks
   * that could forge extra log entries) are replaced and the text is shortened to 200 characters.
   */
  public static String forLog(Object value) {
    if (value == null) {
      return "null";
    }
    String text = CONTROL_CHARACTERS.matcher(value.toString()).replaceAll("?");
    return text.length() > 200 ? text.substring(0, 200) + "..." : text;
  }
}
