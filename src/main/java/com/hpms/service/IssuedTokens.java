package com.hpms.service;

import com.hpms.dto.response.AuthTokenResponse;

import java.time.Duration;

/**
 * Outcome of a completed login: the JSON body for the client plus the refresh token that the
 * controller must deliver exclusively through an HttpOnly cookie.
 */
public record IssuedTokens(AuthTokenResponse body, String refreshToken, Duration refreshTtl) {

    /** Keeps the refresh token out of accidental logging. */
    @Override
    public String toString() {
        return "IssuedTokens[refreshTtl=" + refreshTtl + "]";
    }
}
