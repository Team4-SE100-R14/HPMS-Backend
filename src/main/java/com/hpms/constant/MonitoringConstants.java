package com.hpms.constant;

/**
 * Policy values of vital sign recording and alerting (REQ-REC-01..04).
 */
public final class MonitoringConstants {

    private MonitoringConstants() {
    }

    /** Prefix of a generated sheet code, {@code SH-YY-xxxx}. */
    public static final String VITALS_CODE_PREFIX = "SH";

    /** {@code vital_signs_record.measurement_context} of a bedside sheet of an admitted patient. */
    public static final String CONTEXT_INPATIENT = "INPATIENT";

    /** Authorisation expression of the monitoring routes: bedside charting by nurses and doctors (REQ-REC-01). */
    public static final String BEDSIDE_STAFF = "hasAnyRole('NURSE','DOCTOR')";

    /** Message shown on a field whose value is outside the physiological range (REQ-REC-01 exception 1). */
    public static final String OUT_OF_RANGE_MESSAGE = "Value falls outside acceptable physiological limits.";

    // Physiological bounds of a measured value (REQ-REC-01). Wider than the alert thresholds on purpose: these
    // reject what a human cannot have, the thresholds classify what a patient can have.
    public static final String TEMPERATURE_MIN = "30.0";
    public static final String TEMPERATURE_MAX = "45.0";
    public static final int SYSTOLIC_MIN = 50;
    public static final int SYSTOLIC_MAX = 260;
    public static final int DIASTOLIC_MIN = 30;
    public static final int DIASTOLIC_MAX = 160;
    public static final int PULSE_MIN = 30;
    public static final int PULSE_MAX = 250;
    public static final int RESPIRATORY_MIN = 8;
    public static final int RESPIRATORY_MAX = 60;
    public static final int SPO2_MIN = 50;
    public static final int SPO2_MAX = 100;

    /** AVPU consciousness levels accepted when the nurse records one. */
    public static final String CONSCIOUSNESS_PATTERN = "[AVPU]";

    /** Prefix of a generated alert code, {@code CB-YY-xxxx}. */
    public static final String ALERT_CODE_PREFIX = "CB";

    /** {@code monitoring_setting.setting_key}: Yellow parameters needed for a Yellow alert (rule R2). */
    public static final String SETTING_YELLOW_PARAMETER_COUNT = "YELLOW_PARAMETER_COUNT";
    /** {@code monitoring_setting.setting_key}: minutes during which an alert of the same parameter and level is not repeated. */
    public static final String SETTING_SUPPRESSION_MINUTES = "ALERT_SUPPRESSION_MINUTES";

    /** How long the thresholds and settings read from the database are reused before they are read again. */
    public static final long CONFIG_REFRESH_SECONDS = 60;

    /** Property: time the saving of a sheet waits for its evaluation; a slower one carries on in the worker pool. */
    public static final String EVALUATION_BUDGET_PROPERTY = "${hpms.monitoring.evaluation-budget:200ms}";

    // Worker pool of the evaluations
    public static final int EVALUATION_POOL_CORE = 2;
    public static final int EVALUATION_POOL_MAX = 4;
    public static final int EVALUATION_QUEUE_SIZE = 200;
    public static final String EVALUATION_THREAD_PREFIX = "vitals-eval-";
}
