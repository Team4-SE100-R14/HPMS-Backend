package com.hpms.constant;

/**
 * Policy values for the clinical encounter: sign-off and lock (UC-EXAM-03) and post-lock addenda (UC-EXAM-04).
 */
public final class ClinicalConstants {

    private ClinicalConstants() {
    }

    /** Prefix of a generated addendum code, {@code ADD-YY-xxxx}. */
    public static final String ADDENDUM_CODE_PREFIX = "ADD";

    /** Length limits of an addendum (REQ-EXAM-07). */
    public static final int ADDENDUM_CONTENT_MIN = 10;
    public static final int ADDENDUM_CONTENT_MAX = 2000;
    public static final int ADDENDUM_REASON_MIN = 5;
    public static final int ADDENDUM_REASON_MAX = 255;

    /** Longest treatment conclusion accepted at sign-off. */
    public static final int CONCLUSION_MAX = 2000;

    /** {@code prescription.status} of a prescription still being edited; it blocks the sign-off. */
    public static final String PRESCRIPTION_DRAFT = "DRAFT";

    /** {@code paraclinical_order.overall_status} once every ordered service has a result. */
    public static final String PARACLINICAL_COMPLETED = "COMPLETED";

    /** Authorisation expression for the encounter routes; the role name is {@code Role.DOCTOR}. */
    public static final String DOCTOR_ONLY = "hasRole('DOCTOR')";
}
