package com.hpms.constant;

/** Values shared by the reports and statistics module (UC-REPORT-*). */
public final class ReportConstants {

    private ReportConstants() {
    }

    /** Authorisation expression for the reports only an administrator may run. */
    public static final String ADMIN_ONLY = "hasRole('ADMIN')";

    /** Value of the {@code department} filter that stands for every inpatient department. */
    public static final String ALL_DEPARTMENTS = "ALL";

    /** {@code department.department_type} of the departments that have beds. */
    public static final String INPATIENT_DEPARTMENT_TYPE = "INPATIENT";

    /** Bucket of outcomes for encounters signed before {@code disposition} existed (or closed by the auto-lock). */
    public static final String OUTCOME_UNCLASSIFIED = "UNCLASSIFIED";

    /** Page size limits of the bed usage history. */
    public static final int HISTORY_DEFAULT_SIZE = 50;
    public static final int HISTORY_MAX_SIZE = 200;

    public static final String MSG_NO_INTAKE = "No patient intake records found for the selected timeframe.";
    public static final String MSG_NO_BEDS = "No beds configured for the selected clinical department.";
    public static final String MSG_START_AFTER_END = "Start date cannot exceed end date.";
    public static final String MSG_END_IN_FUTURE = "End date cannot be later than today.";
}
