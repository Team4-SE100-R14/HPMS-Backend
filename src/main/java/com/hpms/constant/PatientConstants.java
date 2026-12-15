package com.hpms.constant;

import java.time.Duration;

/**
 * Policy values for patient intake (UC-ADM-01 lookup, UC-ADM-02 registration).
 */
public final class PatientConstants {

    /**
     * How long a patient's display-masked detail stays cached. Nothing edits a patient yet, so this bounds how
     * stale a cached copy can get; whatever starts editing patients must also evict the entry.
     */
    public static final Duration DETAIL_CACHE_TTL = Duration.ofMinutes(5);

    private PatientConstants() {
    }

    /** Prefix of a generated patient code, {@code BN-YY-xxxx}. */
    public static final String PATIENT_CODE_PREFIX = "BN";

    /** Prefix of a generated lifetime health record code, {@code HSSK-YY-xxxx}. */
    public static final String HEALTH_RECORD_CODE_PREFIX = "HSSK";

    /** Prefixes of a generated allergy code, {@code DU-YY-xxxx}, and medical history code, {@code TS-YY-xxxx}. */
    public static final String ALLERGY_CODE_PREFIX = "DU";
    public static final String MEDICAL_HISTORY_CODE_PREFIX = "TS";

    /** Longest name (substance, condition) and longest note a doctor may enter in a health record. */
    public static final int HEALTH_RECORD_NAME_MAX_LENGTH = 255;
    public static final int HEALTH_RECORD_NOTE_MAX_LENGTH = 2000;

    /** Longest reason for stopping a recorded allergy ({@code drug_allergy_history.deactivation_reason}). */
    public static final int ALLERGY_DEACTIVATION_REASON_MAX_LENGTH = 500;

    /** A lookup returns at most this many patients; a longer list is not something a receptionist can verify. */
    public static final int MAX_SEARCH_RESULTS = 20;

    /** Registration is tried this many times when the database is too busy (US-01.1b) before it reports "busy". */
    public static final int MAX_REGISTRATION_ATTEMPTS = 3;

    /** Escape character for the {@code LIKE} pattern built from a name typed by the user. */
    public static final char LIKE_ESCAPE = '!';

    /** Authorisation expression for intake routes; the role name is {@code Role.RECEPTIONIST}. */
    public static final String RECEPTIONIST_ONLY = "hasRole('RECEPTIONIST')";

    /** Authorisation expression for the patient portal; the role name is {@code Role.PATIENT}. */
    public static final String PATIENT_ONLY = "hasRole('PATIENT')";

    /** Page size of the portal's list of visits when the client sends none, and the most it may ask for. */
    public static final int PORTAL_DEFAULT_PAGE_SIZE = 10;
    public static final int PORTAL_MAX_PAGE_SIZE = 50;
}
