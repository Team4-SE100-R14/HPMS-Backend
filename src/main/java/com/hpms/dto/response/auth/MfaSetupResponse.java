package com.hpms.dto.response.auth;


/**
 * Data needed to enrol an authenticator app. The client renders {@code otpAuthUri} as a QR code.
 */
public record MfaSetupResponse(
        String secret,
        String otpAuthUri,
        long expiresInSeconds
) {
}
