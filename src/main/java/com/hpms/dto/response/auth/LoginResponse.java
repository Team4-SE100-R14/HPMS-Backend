package com.hpms.dto.response;

/**
 * Result of the password step: a short-lived MFA-pending token, not a working session.
 */
public record LoginResponse(
        MfaStep nextStep,
        String mfaToken,
        long expiresInSeconds
) {
}
