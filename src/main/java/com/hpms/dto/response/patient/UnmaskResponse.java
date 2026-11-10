package com.hpms.dto.response.patient;

import com.hpms.constant.PiiConstants;
import com.hpms.enums.PiiField;

/**
 * A revealed PII value. The client must hide it again after {@code displaySeconds}.
 */
public record UnmaskResponse(PiiField attribute, String value, int displaySeconds) {

    public static UnmaskResponse of(PiiField attribute, String value) {
        return new UnmaskResponse(attribute, value, PiiConstants.UNMASK_DISPLAY_SECONDS);
    }

    /** Keeps the plaintext out of accidental logging. */
    @Override
    public String toString() {
        return "UnmaskResponse[attribute=" + attribute + ", displaySeconds=" + displaySeconds + "]";
    }
}
