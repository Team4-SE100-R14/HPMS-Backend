package com.hpms.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Fully authenticated session. {@code recoveryCodes} is only present right after MFA enrolment
 * and is never retrievable again.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AuthTokenResponse(
        String accessToken,
        String tokenType,
        long expiresInSeconds,
        String role,
        List<String> recoveryCodes
) {
}
