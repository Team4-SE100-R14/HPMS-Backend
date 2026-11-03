package com.hpms.service;

/**
 * Lifecycle of an authenticated session after login.
 */
public interface SessionService {

    /**
     * Exchanges a valid refresh token for a new access/refresh token pair (refresh token rotation).
     * Presenting a token that was already rotated is treated as theft: the whole token family is
     * revoked and the request is rejected.
     *
     * @param refreshToken the raw token from the {@code refresh_token} cookie; may be {@code null}
     */
    IssuedTokens refresh(String refreshToken);
}
