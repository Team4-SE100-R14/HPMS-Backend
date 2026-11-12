package com.hpms.service.security.pii;

import com.hpms.enums.PiiField;

/**
 * Display masking required by REQ-ADM-05: keep the first 3 and last 3 digits, replace the rest
 * with {@code x} (CCCD {@code 079xxxxxx123}, phone {@code 090xxxx567}).
 */
public final class PiiMasker {

    private static final int VISIBLE_EDGE = 3;
    /** Width of the {@code *_masked} columns; a malformed value is masked to at most this many characters. */
    private static final int MAX_MASKED_LENGTH = 20;

    private PiiMasker() {
    }

    /**
     * @return {@code null} for {@code null}, empty for a blank value (optional attributes are shown
     *         empty, not as a placeholder), the partly hidden value when it has the expected shape
     *         and otherwise a fully hidden value
     * @throws IllegalArgumentException if the field is never shown masked
     */
    public static String mask(PiiField field, String value) {
        if (!field.isMasked()) {
            throw new IllegalArgumentException(field + " is not a display-masked field");
        }
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        if (trimmed.isEmpty()) {
            return "";
        }
        if (isWellFormed(field, trimmed)) {
            return trimmed.substring(0, VISIBLE_EDGE)
                    + "x".repeat(trimmed.length() - 2 * VISIBLE_EDGE)
                    + trimmed.substring(trimmed.length() - VISIBLE_EDGE);
        }
        return "x".repeat(Math.min(trimmed.length(), MAX_MASKED_LENGTH));
    }

    /** Whether the value has the length and digits-only shape the field is supposed to have. */
    public static boolean isWellFormed(PiiField field, String value) {
        return value != null
                && value.length() == field.maskedLength()
                && value.chars().allMatch(c -> c >= '0' && c <= '9');
    }
}
