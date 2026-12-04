package com.hpms.enums;

/** Whether a vital sign sheet holds all six measured values ({@code vital_signs_record.completeness_status}). */
public enum VitalCompleteness {
    COMPLETE,
    /** At least one value is missing; shown as INCOMPLETE_VITAL_SIGNS on the ward dashboard. */
    INCOMPLETE_VITAL_SIGNS
}
