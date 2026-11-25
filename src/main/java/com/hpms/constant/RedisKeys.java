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
    /** Last events of each reception queue, kept so that a screen that reconnects can be sent what it missed. */
    public static final String QUEUE_EVENTS = ROOT + "queue-events:";
    /** Source of the id of every queue event. */
    public static final String QUEUE_EVENT_SEQUENCE = ROOT + "queue-event-seq";
    /** Display-masked patient detail cached by the front-desk lookup (cache-aside). */
    public static final String PATIENT_DETAIL = ROOT + "patient-detail:";
}
