package com.hpms.constant;

/**
 * Policy values for patient intake (UC-ADM-01 lookup, UC-ADM-02 registration).
 */
public final class PatientConstants {

    private PatientConstants() {
    }

    /** Prefix of a generated patient code, {@code BN-YY-xxxx}. */
    public static final String PATIENT_CODE_PREFIX = "BN";

    /** Prefix of a generated lifetime health record code, {@code HSSK-YY-xxxx}. */
    public static final String HEALTH_RECORD_CODE_PREFIX = "HSSK";

    /** A lookup returns at most this many patients; a longer list is not something a receptionist can verify. */
    public static final int MAX_SEARCH_RESULTS = 20;

    /** Registration is tried this many times when the database is too busy (US-01.1b) before it reports "busy". */
    public static final int MAX_REGISTRATION_ATTEMPTS = 3;

    /** Escape character for the {@code LIKE} pattern built from a name typed by the user. */
    public static final char LIKE_ESCAPE = '!';

    /** Authorisation expression for intake routes; the role name is {@code Role.RECEPTIONIST}. */
    public static final String RECEPTIONIST_ONLY = "hasRole('RECEPTIONIST')";
}
