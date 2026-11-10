package com.hpms.constant;

import java.time.Duration;
import java.time.ZoneId;

/**
 * Policy values for staff and patient accounts (UC-ACC-*).
 */
public final class AccountConstants {

    private AccountConstants() {
    }

    /** The hospital's calendar decides when the year in a generated code changes, not UTC. */
    public static final ZoneId HOSPITAL_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    /** Prefix of a generated staff code, {@code NV-YY-xxxx}. */
    public static final String STAFF_CODE_PREFIX = "NV";

    /** An administrator must explain why an MFA is reset, with at least this many characters. */
    public static final int MIN_MFA_RESET_REASON_LENGTH = 10;

    /** Largest page an administrator can request from a list. */
    public static final int MAX_PAGE_SIZE = 100;

    /** Attempts allowed per patient code: the code is easy to guess, so this protects the other two details. */
    public static final int MAX_ATTEMPTS_PER_CODE = 5;
    public static final Duration CODE_WINDOW = Duration.ofMinutes(15);

    /**
     * Attempts allowed per client address. Generous on purpose: behind a reverse proxy that does not forward the
     * original address, every patient would share one address.
     */
    public static final int MAX_ATTEMPTS_PER_ADDRESS = 30;
    public static final Duration ADDRESS_WINDOW = Duration.ofHours(1);
}
