package com.hpms.service.security.pii;

/**
 * Patient/staff attributes protected at rest. The name is mixed into the blind index so the same
 * digits stored in two different fields never hash to the same value.
 */
public enum PiiField {

    CITIZEN_ID(12),
    PHONE_NUMBER(10),
    EMERGENCY_CONTACT_PHONE(10),
    /** Encrypted and searchable, but not part of the display-masking scope (REQ-ADM-05). */
    HEALTH_INSURANCE_NUMBER(0);

    private final int maskedLength;

    PiiField(int maskedLength) {
        this.maskedLength = maskedLength;
    }

    /** Number of characters a well-formed value has; {@code 0} when the field is never shown masked. */
    public int maskedLength() {
        return maskedLength;
    }

    public boolean isMasked() {
        return maskedLength > 0;
    }
}
