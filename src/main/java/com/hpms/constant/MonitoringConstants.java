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

    // Live alert stream (REQ-REC-03)
    /** Event names of the stream; {@code CLINICAL_ALERT} is the one a banner is opened for. */
    public static final String EVENT_CLINICAL_ALERT = "CLINICAL_ALERT";
    public static final String EVENT_ALERT_ACKNOWLEDGED = "ALERT_ACKNOWLEDGED";
    public static final String EVENT_VITALS_UPDATED = "VITALS_UPDATED";
    /** The replay could not cover the gap: the client must read {@code /alerts/unacknowledged}. */
    public static final String EVENT_RESYNC = "RESYNC";
    /** A sheet was voided: its bed card falls back to the newest valid sheet and its alerts are marked. */
    public static final String EVENT_VITALS_VOIDED = "VITALS_VOIDED";
    public static final String RESYNC_DATA = "{\"reason\":\"REPLAY_INCOMPLETE\"}";

    /** Replay buffer of a ward: the last 5 minutes or 500 events, whichever limit is reached first. */
    public static final java.time.Duration REPLAY_MAX_AGE = java.time.Duration.ofMinutes(5);
    public static final int REPLAY_MAX_EVENTS = 500;
    /** Buffers nobody has appended to for this long are removed by Redis (the counter is kept, see the buffer). */
    public static final java.time.Duration BUFFER_IDLE_TTL = java.time.Duration.ofHours(1);

    public static final long HEARTBEAT_MILLIS = 30_000;
    /** Streams one user may hold (several screens); the oldest is closed beyond this. */
    public static final int MAX_STREAMS_PER_USER = 5;
    /** Unacknowledged alerts returned by the catch-up query. */
    public static final int UNACKNOWLEDGED_LIMIT = 200;
    public static final String LAST_EVENT_ID_HEADER = "Last-Event-ID";

    // Voiding and reading the history of sheets
    public static final int MIN_VOID_REASON_LENGTH = 5;
    public static final int MAX_VOID_REASON_LENGTH = 255;
    public static final int DEFAULT_HISTORY_PAGE_SIZE = 20;
    public static final int MAX_HISTORY_PAGE_SIZE = 100;

    // Worker pool of the evaluations
    public static final int EVALUATION_POOL_CORE = 2;
    public static final int EVALUATION_POOL_MAX = 4;
    public static final int EVALUATION_QUEUE_SIZE = 200;
    public static final String EVALUATION_THREAD_PREFIX = "vitals-eval-";
}
