package com.hpms.util;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Small helpers for cleaning up text typed by users before it is validated, compared or stored.
 */
public final class TextUtil {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private TextUtil() {
    }

    /** @return the text without leading and trailing whitespace, or {@code null} when it is {@code null} or blank */
    public static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /**
     * @return the text trimmed with every run of whitespace replaced by one space, or {@code null} when it is
     *         {@code null} or blank
     */
    public static String collapseWhitespace(String value) {
        String stripped = blankToNull(value);
        return stripped == null ? null : WHITESPACE.matcher(stripped).replaceAll(" ");
    }

    /**
     * Canonical form of an identifier that is compared case-insensitively, such as a health insurance number:
     * trimmed and upper-cased independently of the server's locale.
     *
     * @return {@code null} when the value is {@code null} or blank
     */
    public static String normalizeCode(String value) {
        String stripped = blankToNull(value);
        return stripped == null ? null : stripped.toUpperCase(Locale.ROOT);
    }
}
