package com.hpms.constant;

import java.time.Duration;

/**
 * Fixed authentication policy values (UC-AUTH-01 / UC-AUTH-02).
 */
public final class AuthConstants {

    private AuthConstants() {
    }

    // Password login lockout
    /** Consecutive failures that lock the account of a patient. */
    public static final int MAX_FAILED_LOGIN_ATTEMPTS_PATIENT = 10;
    /** Consecutive failures that lock the account of a member of the staff. */
    public static final int MAX_FAILED_LOGIN_ATTEMPTS_STAFF = 5;
    public static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    // MFA step
    public static final int MAX_MFA_ATTEMPTS = 3;
    public static final Duration MFA_SESSION_TTL = Duration.ofMinutes(10);

    // Workstation lock
    /** How many times a workstation lock is tried when another request changes the same session at once. */
    public static final int WORKSTATION_LOCK_MAX_TRIES = 3;

    /** Consecutive wrong unlock passwords that immediately revoke the session. */
    public static final int MAX_WORKSTATION_UNLOCK_ATTEMPTS = 5;
    /** Inactivity timeout for clinical and front-desk workstations. */
    public static final Duration WORKSTATION_CLINICAL_IDLE_TIMEOUT = Duration.ofMinutes(15);
    /** Inactivity timeout for administrator workstations. */
    public static final Duration WORKSTATION_ADMIN_IDLE_TIMEOUT = Duration.ofMinutes(10);
    /** How long Redis may answer for the lock state of a session before the database is asked again. */
    public static final Duration WORKSTATION_LOCK_CACHE_TTL = Duration.ofMinutes(1);

    // Token lifetimes
    public static final Duration ACCESS_TOKEN_TTL = Duration.ofMinutes(15);
    /** How long past its expiry an access token may still be accepted (the default of Spring's token check). */
    public static final Duration ACCESS_TOKEN_CLOCK_SKEW = Duration.ofMinutes(1);
    public static final Duration REFRESH_TOKEN_TTL = Duration.ofDays(7);

    // Stream tickets: let a browser EventSource, which cannot send a Bearer header, open an SSE stream
    /** How long a ticket can be exchanged; short because it travels in a URL. */
    public static final Duration STREAM_TICKET_TTL = Duration.ofSeconds(30);
    public static final String STREAM_TICKET_PARAM = "ticket";
    /** 256 bits, so a ticket cannot be guessed. */
    public static final int STREAM_TICKET_BYTES = 32;

    // TOTP (RFC 6238)
    public static final String TOTP_ISSUER = "HPMS";
    public static final int TOTP_DIGITS = 6;
    public static final int TOTP_PERIOD_SECONDS = 30;
    public static final int TOTP_WINDOW_STEPS = 1;

    // Recovery codes
    public static final int RECOVERY_CODE_COUNT = 8;
    public static final int RECOVERY_CODE_LENGTH = 10;

    // JWT
    public static final String JWT_ISSUER = "hpms-backend";
    public static final String CLAIM_TOKEN_TYPE = "token_type";
    public static final String CLAIM_ROLE = "role";
    public static final String CLAIM_SESSION_ID = "sid";
    public static final String CLAIM_DEPARTMENT_IDS = "khoaPhongIds";
    /** Present and true on an access token issued while the user still holds a temporary password. */
    public static final String CLAIM_PASSWORD_CHANGE_REQUIRED = "pwd_change_required";
    public static final String TOKEN_TYPE_MFA_PENDING = "mfa_pending";
    public static final String TOKEN_TYPE_ACCESS = "access";

    // Authorities derived from the token type
    public static final String AUTHORITY_MFA_PENDING = "MFA_PENDING";
    public static final String AUTHORITY_ACCESS = "TOKEN_ACCESS";
    /** Granted instead of {@link #AUTHORITY_ACCESS} to a token that may only change the password or log out. */
    public static final String AUTHORITY_PASSWORD_CHANGE = "PASSWORD_CHANGE_ONLY";

    // Refresh cookie
    public static final String REFRESH_COOKIE_NAME = "refresh_token";
    public static final String REFRESH_COOKIE_PATH = "/api/v1/auth";
}
