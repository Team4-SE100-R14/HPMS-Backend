package com.hpms.service.auth;

import com.hpms.dto.response.auth.AuthTokenResponse;

import java.time.Duration;
import java.util.List;

/**
 * Outcome of a completed login: the JSON body for the client plus the refresh
 * token that the
 * controller must deliver exclusively through an HttpOnly cookie.
 */
public record IssuedTokens(AuthTokenResponse body, String refreshToken, Duration refreshTtl) {

    /**
     * Copy of these tokens whose response body also carries the one-time MFA
     * recovery codes.
     */
    public IssuedTokens withRecoveryCodes(List<String> recoveryCodes) {
        AuthTokenResponse b = body;
        return new IssuedTokens(
                new AuthTokenResponse(b.accessToken(), b.tokenType(), b.expiresInSeconds(), b.role(), recoveryCodes,
                        b.mustChangePassword()),
                refreshToken, refreshTtl);
    }

    /** Keeps the refresh token out of accidental logging. */
    @Override
    public String toString() {
        return "IssuedTokens[refreshTtl=" + refreshTtl + "]";
    }
}
