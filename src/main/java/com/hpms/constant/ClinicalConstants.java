package com.hpms.constant;

import com.hpms.enums.PrescriptionStatus;

import java.time.Duration;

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

    /** Request header carrying the client's key for an addendum, and the shape a key may have. */
    public static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    public static final String IDEMPOTENCY_KEY_PATTERN = "[A-Za-z0-9_-]{16,64}";
    /** Response header set on the answer to a retried request, which created nothing new. */
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";

    /** {@code closure_note} the 24-hour auto-lock job writes; the database allows a jump to COMPLETED only with it. */
    public static final String AUTO_LOCK_NOTE = "AUTO_LOCKED_24H_INACTIVITY";

    /** Status the API reports for a visit closed by the 24-hour job; it is never stored, the database has COMPLETED. */
    public static final String AUTO_LOCKED_STATUS = "AUTO_LOCKED";

    /** How long after the reception an unfinished visit is locked. Fixed by policy, so it is not a setting. */
    public static final Duration AUTO_LOCK_AFTER = Duration.ofHours(24);
    /** How many overdue visits the auto-lock job reads at a time. */
    public static final int AUTO_LOCK_BATCH_SIZE = 100;

    /** Length of the clinical symptoms a doctor records (REQ-EXAM-03), once the edges are trimmed. */
    public static final int SYMPTOMS_MIN = 5;
    public static final int SYMPTOMS_MAX = 2000;

    /** Longest treatment conclusion accepted at sign-off. */
    public static final int CONCLUSION_MAX = 2000;

    /** Maximum secondary/comorbid ICD-10 diagnoses per stage (PRELIMINARY or FINAL). */
    public static final int MAX_SECONDARY_DIAGNOSES = 10;

    /** {@code prescription.status} of a prescription still being edited; it blocks the sign-off. */
    public static final String PRESCRIPTION_DRAFT = PrescriptionStatus.DRAFT.name();

    /** {@code prescription.status} of an issued prescription: it is final, a later one can only replace it. */
    public static final String PRESCRIPTION_LOCKED = PrescriptionStatus.LOCKED.name();

    /** {@code prescription.status} of a draft that was cancelled: kept as history, it no longer counts. */
    public static final String PRESCRIPTION_CANCELLED = PrescriptionStatus.CANCELLED.name();

    /** Authorisation expression for the encounter routes; the role name is {@code Role.DOCTOR}. */
    public static final String DOCTOR_ONLY = "hasRole('DOCTOR')";
}
