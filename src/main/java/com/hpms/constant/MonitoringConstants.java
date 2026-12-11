package com.hpms.constant;

import java.time.Duration;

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

    // Live alert stream (REQ-REC-03). The names below are the "event:" lines the web client listens for.
    /** A new alert: the client opens a banner for it. This is the only event that carries an id. */
    public static final String EVENT_CLINICAL_ALERT = "CLINICAL_ALERT";
    /** Someone took an alert over: the other screens of the ward close its banner. */
    public static final String EVENT_ALERT_ACKNOWLEDGED = "ALERT_ACKNOWLEDGED";
    /** New values of a patient (sent for every valid sheet): the bed card refreshes, no banner opens. */
    public static final String EVENT_VITALS_UPDATED = "VITALS_UPDATED";
    /** The replay could not cover the gap: the client must read {@code /alerts/unacknowledged}. */
    public static final String EVENT_RESYNC = "RESYNC";
    /** A sheet was voided: its bed card falls back to the newest valid sheet and its alerts are marked. */
    public static final String EVENT_VITALS_VOIDED = "VITALS_VOIDED";
    /** A bed was given to a patient, released or put out of use: its card changes on every board of the ward. */
    public static final String EVENT_BED_UPDATED = "BED_UPDATED";
    /** The data line of the RESYNC event. */
    public static final String RESYNC_DATA = "{\"reason\":\"REPLAY_INCOMPLETE\"}";

    /** Replay buffer of a ward: the last 5 minutes or 500 events, whichever limit is reached first. */
    public static final Duration REPLAY_MAX_AGE = Duration.ofMinutes(5);
    /** The 500-event half of the replay limit above. */
    public static final int REPLAY_MAX_EVENTS = 500;
    /** Buffers nobody has appended to for this long are removed by Redis (the counter is kept, see the buffer). */
    public static final Duration BUFFER_IDLE_TTL = Duration.ofHours(1);

    /** A ": ping" line is sent on every open stream this often, so proxies do not close an idle connection. */
    public static final long HEARTBEAT_MILLIS = 30_000;
    /** Streams one user may hold (several screens); the oldest is closed beyond this. */
    public static final int MAX_STREAMS_PER_USER = 5;
    /** Unacknowledged alerts returned by the catch-up query. */
    public static final int UNACKNOWLEDGED_LIMIT = 200;
    /** Header in which a reconnecting client sends the id of the last event it received. */
    public static final String LAST_EVENT_ID_HEADER = "Last-Event-ID";

    // Voiding a sheet and reading the history of sheets
    /** Shortest void reason accepted, after the surrounding blanks are removed. */
    public static final int MIN_VOID_REASON_LENGTH = 5;
    /** Longest void reason; it is also the width of the {@code void_reason} column. */
    public static final int MAX_VOID_REASON_LENGTH = 255;
    /** Sheets per page of the history when the client does not say. */
    public static final int DEFAULT_HISTORY_PAGE_SIZE = 20;
    /** Largest page of the history a client may ask for. */
    public static final int MAX_HISTORY_PAGE_SIZE = 100;

    // Worker pool that evaluates sheets after they are saved (see VitalSignsEvaluationDispatcher)
    /** Threads that are always kept. */
    public static final int EVALUATION_POOL_CORE = 2;
    /** Threads at most, used only when the queue below is full. */
    public static final int EVALUATION_POOL_MAX = 4;
    /** Evaluations that may wait for a thread; when it is full the saving thread evaluates the sheet itself. */
    public static final int EVALUATION_QUEUE_SIZE = 200;
    /** Name prefix of the threads, to find them in a thread dump or a log line. */
    public static final String EVALUATION_THREAD_PREFIX = "vitals-eval-";
}
