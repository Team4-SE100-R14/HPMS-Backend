package com.hpms.enums;

/**
 * Where a condition of a patient's medical history stands.
 * Stored in {@code medical_history.status} and validated by {@code chk_medical_history_status}.
 */
public enum MedicalHistoryStatus {

    /** The patient still has the condition. */
    ONGOING,

    /** The patient had the condition in the past. */
    PAST,

    /** The condition was treated. */
    TREATED;

    /** @return {@code true} when {@code value} is the name of this status */
    public boolean is(String value) {
        return name().equals(value);
    }
}
