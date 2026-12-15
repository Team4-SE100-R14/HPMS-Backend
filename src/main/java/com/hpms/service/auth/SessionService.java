package com.hpms.service.auth;

import com.hpms.entity.auth.Session;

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

    /**
     * Ends the caller's session: its refresh tokens are revoked and its access tokens stop working
     * immediately. Idempotent for sessions that are already gone.
     *
     * @param userId     the authenticated user (JWT {@code sub})
     * @param sessionId  the session the presented access token belongs to (JWT {@code sid})
     * @param allDevices {@code true} to end every active session of the user, not only this one
     */
    void logout(String userId, String sessionId, boolean allDevices);

    /**
     * Ends the session that owns the refresh token, for a caller whose access token has already expired. A locked
     * workstation may be logged out this way; an invalid, expired or reused token is rejected as in a refresh.
     *
     * @param refreshToken the raw token from the {@code refresh_token} cookie; may be {@code null}
     * @param allDevices   {@code true} to end every active session of the user, not only this one
     */
    void logoutByRefreshToken(String refreshToken, boolean allDevices);

    /**
     * Ends every active session of the user: refresh tokens are revoked and their access tokens stop
     * working immediately. Used when an administrator locks an account or resets a credential.
     */
    void endAllSessions(String userId);

    /**
     * Revokes every session belonging to the same token family as {@code session}.
     */
    void revokeSessionFamily(Session session);
}
