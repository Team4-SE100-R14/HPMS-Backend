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

    public static final String ADMIN_DOCTOR_NURSE = "hasAnyRole('ADMIN', 'DOCTOR', 'NURSE')";

    /** Longest lists of individual cases the medication safety report returns; the counts always cover them all. */
    public static final int MAX_CASE_LIST = 200;
    /** Pairs of interacting drugs the medication safety report ranks. */
    public static final int TOP_PAIRS = 10;

    /** Page size limits of the audit log search (UC-REPORT-05). */
    public static final int AUDIT_DEFAULT_SIZE = 50;
    public static final int AUDIT_MAX_SIZE = 200;
    public static final int AUDIT_ENTITY_MAX = 100;
    public static final int AUDIT_TARGET_MAX = 50;

    /** Rows an export reads from the database at a time (the audit trail and the bed history are streamed). */
    public static final int EXPORT_PAGE_SIZE = 1000;
    /** An XLSX sheet holds 1,048,576 rows; a longer table continues on a further sheet. */
    public static final int SHEET_ROW_LIMIT = 1_000_000;
    /** Rows of a PDF table written before the page is flushed, so a long table never sits in memory. */
    public static final int PDF_CHUNK_ROWS = 500;
    public static final String EXPORT_STATUS_COMPLETED = "COMPLETED";
    public static final String EXPORT_STATUS_FAILED = "FAILED";
    public static final String HOSPITAL_NAME_PROPERTY = "${hpms.report.hospital-name:Hospital & Patient Management System (HPMS)}";

    public static final String MSG_NO_PRESCRIPTIONS = "No locked prescriptions found for the selected criteria.";
    public static final String MSG_NO_AUDIT_LOGS = "No system activity logs found matching the specified criteria.";

    public static final String MSG_NO_INTAKE = "No patient intake records found for the selected timeframe.";
    public static final String MSG_NO_BEDS = "No beds configured for the selected clinical department.";
    public static final String MSG_NO_DIAGNOSES = "No valid diagnostic data found for the selected criteria.";
    public static final String MSG_INCOMPLETE_CODING = "Incomplete diagnostic coding detected.";
    public static final String MSG_MIN_READINGS = "Minimum 2 readings required for trajectory visualization.";
    public static final String MSG_START_AFTER_END = "Start date cannot exceed end date.";
    public static final String MSG_END_IN_FUTURE = "End date cannot be later than today.";

    // --- UC-REPORT-07: monthly operational metrics and the AI summary ---

    /** Default number of months a report compares (the evaluation month and the two before it). */
    public static final int AI_REPORT_MONTHS = 3;
    /** An administrator may widen the comparison window up to a full year. */
    public static final int AI_REPORT_MAX_MONTHS = 12;

    /** A manual trigger is refused for this long after a run of the same evaluation month. */
    public static final int AI_REPORT_COOLDOWN_MINUTES = 15;

    /** Default number of diagnoses the monthly metrics compare. */
    public static final int AI_REPORT_TOP_DISEASES = 5;
    /** An administrator may ask for at most this many diagnoses. */
    public static final int AI_REPORT_MAX_TOP_DISEASES = 15;
    /** The previous month is read this deep so every code of the newer top list can be compared. */
    public static final int AI_REPORT_COMPARISON_DEPTH = 50;

    /** {@code monthly_ai_report.trigger_mode}. */
    public static final String AI_TRIGGER_MANUAL = "MANUAL";
    public static final String AI_TRIGGER_SCHEDULED = "SCHEDULED";

    /** {@code monthly_ai_report.fact_check_status}. */
    public static final String AI_STATUS_PENDING = "PENDING";
    public static final String AI_STATUS_UNAVAILABLE = "AI_UNAVAILABLE";
    /** Terminal statuses written back by the AWS pipeline. */
    public static final String AI_STATUS_VERIFIED = "VERIFIED";
    public static final String AI_STATUS_FAILED = "FAILED";

    /** The message of the SRS when the AI step could not run. */
    public static final String MSG_AI_SUMMARY_UNAVAILABLE =
            "AI summary unavailable. Delivering standard statistical report.";
    public static final String MSG_AI_TRIGGER_ACCEPTED = "AI report workflow triggered.";

    /** The immutable legal notice every AI briefing must carry (SRS REQ-REPORT-07). */
    public static final String AI_REPORT_DISCLAIMER = "DISCLAIMER: This summary is generated automatically by "
            + "Artificial Intelligence for executive operational reference only. It does not replace formal clinical, "
            + "accounting, or audit reports. Administrators must verify cited numbers against the attached primary "
            + "report before making operational decisions.";
}
