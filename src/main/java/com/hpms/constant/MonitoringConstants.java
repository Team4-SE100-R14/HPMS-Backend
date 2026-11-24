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
}
