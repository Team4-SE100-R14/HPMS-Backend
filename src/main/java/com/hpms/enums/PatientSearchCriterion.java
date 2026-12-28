package com.hpms.enums;

/**
 * The way a patient lookup was made. Only this name, never the value typed in, is written to the audit trail.
 */
public enum PatientSearchCriterion {
    CITIZEN_ID,
    PHONE_NUMBER,
    NAME,
    NAME_AND_BIRTH_DATE,
    /** The request did not name exactly one way to search. */
    INVALID
}
