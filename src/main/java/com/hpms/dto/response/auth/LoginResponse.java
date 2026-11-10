package com.hpms.dto.response.auth;

import com.hpms.enums.MfaStep;

/**
 * Result of the password step: a short-lived MFA-pending token, not a working session.
 */
public record LoginResponse(
        MfaStep nextStep,
        String mfaToken,
        long expiresInSeconds
) {
}
