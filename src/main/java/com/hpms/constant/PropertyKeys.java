package com.hpms.constant;

/**
 * Names and values of the configuration properties that switch an implementation on, for use in
 * {@code @ConditionalOnProperty}. The properties themselves are declared in {@code application.yml}.
 */
public final class PropertyKeys {

    private PropertyKeys() {
    }

    public static final String RATE_LIMIT_STORE = "app.security.rate-limit-store";
    public static final String LOGIN_ATTEMPT_STORE = "app.security.login-attempt-store";
    public static final String MFA_SESSION_STORE = "app.security.mfa-session-store";
    public static final String TOKEN_REVOCATION_STORE = "app.security.token-revocation-store";
    public static final String PII_BACKFILL_ON_STARTUP = "app.security.pii.backfill-on-startup";

    /** Switches the job that locks visits left unsigned for 24 hours on or off (on by default). */
    public static final String ENCOUNTER_AUTO_LOCK_ENABLED = "app.encounter.auto-lock.enabled";
    /** How often the job runs, as an ISO-8601 duration; every 15 minutes by default. */
    public static final String ENCOUNTER_AUTO_LOCK_INTERVAL = "${app.encounter.auto-lock.interval:PT15M}";

    /** Value of a {@code *-store} property that keeps the state in the application's memory. */
    public static final String STORE_MEMORY = "memory";
    /** Value of a {@code *-store} property that keeps the state in Redis (the default). */
    public static final String STORE_REDIS = "redis";
}
