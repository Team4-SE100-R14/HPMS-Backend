package com.hpms.enums;

/**
 * Outcome status of a specific safety evaluation component (allergy or DDI).
 * Stored in {@code medication_safety_check.allergy_check_result} and {@code ddi_check_result}.
 */
public enum SafetyCheckResult {

    /** Check completed with no safety conflicts detected. */
    PASSED,

    /** Active allergy sensitivity or drug-drug interaction detected. */
    CONFLICT,

    /**
     * No conflict was found, but at least one ingredient pair could not be checked (the external interaction
     * service was unreachable, failed or is not configured). Shown to the clinician as an informational warning so
     * that it is never mistaken for a verified {@link #PASSED}; it does not by itself change the system decision.
     */
    UNVERIFIED;

    public boolean isPassed() {
        return this == PASSED;
    }

    public boolean isConflict() {
        return this == CONFLICT;
    }

    public boolean isUnverified() {
        return this == UNVERIFIED;
    }

    public static SafetyCheckResult from(String raw) {
        if (raw == null || raw.isBlank()) {
            return CONFLICT;
        }
        for (SafetyCheckResult result : values()) {
            if (result.name().equalsIgnoreCase(raw.trim())) {
                return result;
            }
        }
        return CONFLICT;
    }
}
