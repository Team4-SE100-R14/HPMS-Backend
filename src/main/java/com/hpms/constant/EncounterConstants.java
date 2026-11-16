package com.hpms.constant;

/**
 * Policy values for the reception of a visit (UC-ADM-03): classification, queue and numbering.
 */
public final class EncounterConstants {

    private EncounterConstants() {
    }

    /** Prefix of a generated visit code, {@code PK-YY-xxxx}. */
    public static final String ENCOUNTER_CODE_PREFIX = "PK";

    /** Length of the reason for the visit (US-01.3). */
    public static final int CHIEF_COMPLAINT_MIN = 3;
    public static final int CHIEF_COMPLAINT_MAX = 255;

    /** Priority of an emergency visit; the lowest number is called first. */
    public static final int PRIORITY_EMERGENCY = 1;
    /** Priority of every other visit, called in order of arrival. */
    public static final int PRIORITY_STANDARD = 2;

    /** The two queues of the reception. */
    public static final String DEPARTMENT_EMERGENCY = "DEP_EMERGENCY";
    public static final String DEPARTMENT_OUTPATIENT = "DEP_OUTPATIENT";

    /** A queue number is taken again when the database is too busy, up to this many attempts. */
    public static final int MAX_QUEUE_ATTEMPTS = 3;

    /** Page sizes of a queue listing. */
    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;

    /** Roles that may read a queue; a nurse or a doctor only sees the queues of their own departments. */
    public static final String QUEUE_VIEWERS = "hasAnyRole('RECEPTIONIST', 'NURSE', 'DOCTOR')";
}
