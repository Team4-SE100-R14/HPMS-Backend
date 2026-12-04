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

    /** Authorisation expressions for the reports a doctor may run as well. */
    public static final String ADMIN_OR_DOCTOR = "hasAnyRole('ADMIN', 'DOCTOR')";
    public static final String DOCTOR_ONLY = "hasRole('DOCTOR')";

    /** Sizes of the disease ranking the user may ask for. */
    public static final int TOP_SMALL = 10;
    public static final int TOP_LARGE = 50;

    /** {@code system_audit_log.data_entity} of the report that flags incomplete diagnostic coding. */
    public static final String ENTITY_ICD_REPORT = "report.icd_frequency";
    public static final String ENTITY_VITAL_TREND_REPORT = "report.vital_trends";

    /** Shape of a patient code, {@code BN-YY-xxxx}. */
    public static final String PATIENT_CODE_REGEX = "BN-\\d{2}-\\d{4,}";

    /** Most points of one vital sign series a response carries; buckets always cover all of them. */
    public static final int MAX_SERIES_POINTS = 5000;

    public static final String MSG_NO_INTAKE = "No patient intake records found for the selected timeframe.";
    public static final String MSG_NO_BEDS = "No beds configured for the selected clinical department.";
    public static final String MSG_NO_DIAGNOSES = "No valid diagnostic data found for the selected criteria.";
    public static final String MSG_INCOMPLETE_CODING = "Incomplete diagnostic coding detected.";
    public static final String MSG_MIN_READINGS = "Minimum 2 readings required for trajectory visualization.";
    public static final String MSG_START_AFTER_END = "Start date cannot exceed end date.";
    public static final String MSG_END_IN_FUTURE = "End date cannot be later than today.";
}
