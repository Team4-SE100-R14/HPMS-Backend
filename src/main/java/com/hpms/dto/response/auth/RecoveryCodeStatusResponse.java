package com.hpms.dto.response.auth;

/**
 * How many of the caller's MFA recovery codes can still be used.
 *
 * @param remainingCount codes not used yet
 * @param totalCount     codes issued in one set
 * @param mfaEnabled     whether the account has an authenticator set up; without one it has no codes either
 */
public record RecoveryCodeStatusResponse(long remainingCount, int totalCount, boolean mfaEnabled) {
}
