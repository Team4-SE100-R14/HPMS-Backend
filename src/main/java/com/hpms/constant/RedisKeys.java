package com.hpms.constant;

/**
 * Key prefixes for everything the application keeps in Redis, so that two features can never pick the same
 * prefix by accident and an operator can find every key with {@code hpms:*}.
 */
public final class RedisKeys {

    private RedisKeys() {
    }

    public static final String ROOT = "hpms:";

    /** Attempt counters of the public patient-account registration. */
    public static final String ATTEMPTS = ROOT + "attempts:";
    /** Number of failed password/OTP checks per user. */
    public static final String LOGIN_FAILURES = ROOT + "login-failures:";
    /** Temporary lock set after too many failed checks. */
    public static final String LOGIN_LOCK = ROOT + "login-lock:";
    /** Login step waiting for its second factor. */
    public static final String MFA_SESSION = ROOT + "mfa-session:";
    /** Sessions whose access tokens must no longer be accepted. */
    public static final String REVOKED_SESSION = ROOT + "revoked-session:";
    /** Cached lock state of a session's workstation; the session row in the database is the source of truth. */
    public static final String WORKSTATION_LOCK = ROOT + "workstation-lock:";
    /** One-time tickets that open an SSE stream; the key holds the SHA-256 of the ticket, never the ticket. */
    public static final String STREAM_TICKET = ROOT + "stream-ticket:";
    /** Last events of each reception queue, kept so that a screen that reconnects can be sent what it missed. */
    public static final String QUEUE_EVENTS = ROOT + "queue-events:";
    /** Source of the id of every queue event. */
    public static final String QUEUE_EVENT_SEQUENCE = ROOT + "queue-event-seq";
    /** Display-masked patient detail cached by the front-desk lookup (cache-aside). */
    public static final String PATIENT_DETAIL = ROOT + "patient-detail:";
    /** Cooldown of an alert per inpatient, parameter and level (UC-REC-05.4.a). */
    public static final String ALERT_COOLDOWN = ROOT + "alert-cooldown:";
    /** The counter that numbers every broadcast alert (the SSE event id), one for all wards. */
    public static final String ALERT_SEQUENCE = ROOT + "alert-sequence";
    /** Per-ward replay buffer of broadcast alerts: a sorted set scored by the event id. */
    public static final String ALERT_BUFFER = ROOT + "alert-buffer:";
    /** Per-ward highest event id that fell out of the replay buffer by size or age. */
    public static final String ALERT_BUFFER_TRIMMED = ROOT + "alert-buffer-trimmed:";
    /** What RxCheck answered about a pair of active ingredients, by a digest of the pair. */
    public static final String DRUG_INTERACTION = ROOT + "drug-interaction:";
    /** Cooldown of a manual monthly AI report per evaluation month (UC-REPORT-07). */
    public static final String AI_REPORT_COOLDOWN = ROOT + "ai-report-cooldown:";
}
