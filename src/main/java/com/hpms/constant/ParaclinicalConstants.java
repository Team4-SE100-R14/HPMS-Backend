package com.hpms.constant;

/**
 * Policy values for paraclinical orders and results: ordering (UC-CLS-01), intake (UC-CLS-02) and results with
 * files (UC-CLS-03).
 */
public final class ParaclinicalConstants {

    private ParaclinicalConstants() {
    }

    /** Prefix of a generated order code, {@code CLS-YY-xxxx}. */
    public static final String ORDER_CODE_PREFIX = "CLS";
    /** Prefix of a generated service line code, {@code CTCLS-YY-xxxx}. */
    public static final String DETAIL_CODE_PREFIX = "CTCLS";

    /** Length limits of the provisional diagnosis (REQ-PARAC-01). */
    public static final int PROVISIONAL_DIAGNOSIS_MIN = 3;
    public static final int PROVISIONAL_DIAGNOSIS_MAX = 500;

    /** Most services one order may hold: far above any real consultation, it only bounds a hostile request. */
    public static final int MAX_SERVICES_PER_ORDER = 30;

    /** Page size limits of the technician worklist. */
    public static final int WORKLIST_DEFAULT_PAGE_SIZE = 20;
    public static final int WORKLIST_MAX_PAGE_SIZE = 100;

    /** Authorisation expressions; the role names are {@code Role.DOCTOR} and {@code Role.PARACLINICAL_TECHNICIAN}. */
    public static final String DOCTOR_ONLY = "hasRole('DOCTOR')";
    public static final String TECHNICIAN_ONLY = "hasRole('PARACLINICAL_TECHNICIAN')";
}
