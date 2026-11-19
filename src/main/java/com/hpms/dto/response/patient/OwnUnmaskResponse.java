package com.hpms.dto.response.patient;

import com.hpms.enums.PiiField;

import java.util.Map;

/**
 * The full values a patient asked for, by attribute. A value the patient never gave is {@code null}. There is no
 * time limit to show them for: they are the patient's own data, so the screen is not told to hide them again.
 */
public record OwnUnmaskResponse(Map<PiiField, String> values) {

    /** The values are personal data and never reach a log. */
    @Override
    public String toString() {
        return "OwnUnmaskResponse[attributes=" + values.keySet() + "]";
    }
}
