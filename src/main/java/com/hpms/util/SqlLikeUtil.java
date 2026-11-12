package com.hpms.util;

/**
 * Helpers for building {@code LIKE} patterns from text typed by a user.
 */
public final class SqlLikeUtil {

    private SqlLikeUtil() {
    }

    /**
     * Escapes the characters that mean something in a {@code LIKE} pattern ({@code %}, {@code _} and the escape
     * character itself), so the text is matched literally. The query must say {@code ... like :p escape '<escape>'}.
     */
    public static String escape(String text, char escape) {
        String escapeText = String.valueOf(escape);
        return text.replace(escapeText, escapeText + escapeText)
                .replace("%", escapeText + "%")
                .replace("_", escapeText + "_");
    }

    /** Pattern that matches any value containing {@code text}, treating the text literally. */
    public static String containsPattern(String text, char escape) {
        return "%" + escape(text, escape) + "%";
    }
}
