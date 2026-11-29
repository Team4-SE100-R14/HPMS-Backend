package com.hpms.enums;

/**
 * Clinical safety governance decision for an electronic prescription evaluation (UC-PRES-04.5).
 * Stored in {@code medication_safety_check.system_decision} and validated by {@code chk_safety_check_decision}.
 */
public enum SafetyDecision {

    /** No allergy or dangerous drug-drug interactions detected; safe to sign immediately. */
    ALLOW,

    /** Moderate interaction or mild allergy detected; requires clinician justification (>= 5 chars) to sign. */
    WARNING,

    /** Severe contraindication or life-threatening reaction detected; hard-stop refusal to sign. */
    BLOCK;

    public boolean isBlocking() {
        return this == BLOCK;
    }

    public boolean isWarning() {
        return this == WARNING;
    }

    public boolean isAllowed() {
        return this == ALLOW;
    }

    public boolean canProceed(boolean hasValidJustification) {
        return this == ALLOW || (this == WARNING && hasValidJustification);
    }

    public static SafetyDecision from(String raw) {
        if (raw == null || raw.isBlank()) {
            return BLOCK;
        }
        for (SafetyDecision decision : values()) {
            if (decision.name().equalsIgnoreCase(raw.trim())) {
                return decision;
            }
        }
        return BLOCK;
    }
}
