package com.hpms.dto.response;

import com.hpms.service.security.pii.PiiField;

/**
 * A revealed PII value. The client must hide it again after {@code displaySeconds}.
 */
public record UnmaskResponse(PiiField attribute, String value, int displaySeconds) {

    /** Plaintext must not stay on screen longer than this (REQ-ADM-06). */
    public static final int DISPLAY_SECONDS = 30;

    public static UnmaskResponse of(PiiField attribute, String value) {
        return new UnmaskResponse(attribute, value, DISPLAY_SECONDS);
    }

    /** Keeps the plaintext out of accidental logging. */
    @Override
    public String toString() {
        return "UnmaskResponse[attribute=" + attribute + ", displaySeconds=" + displaySeconds + "]";
    }
}
