package com.hpms.dto.response.auth;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Fully authenticated session. {@code recoveryCodes} is only present right after MFA enrolment
 * and is never retrievable again. {@code mustChangePassword} tells the client the user holds a temporary
 * password: the token only allows changing it (or logging out) until that is done.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AuthTokenResponse(
        String accessToken,
        String tokenType,
        long expiresInSeconds,
        String role,
        List<String> recoveryCodes,
        boolean mustChangePassword
) {

    /** A session of a user who is free to use the system. */
    public AuthTokenResponse(String accessToken, String tokenType, long expiresInSeconds, String role,
                             List<String> recoveryCodes) {
        this(accessToken, tokenType, expiresInSeconds, role, recoveryCodes, false);
    }
}
