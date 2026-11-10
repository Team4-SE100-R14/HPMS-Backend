package com.hpms.service.security.token;

import java.time.Instant;

/**
 * Registry of sessions whose access tokens must be rejected before they expire (token-family
 * reuse, and later logout and account lock). The refresh token is revoked authoritatively in the
 * {@code session} table; this store only has to cover the remaining access-token lifetime, which
 * is why an in-memory implementation is acceptable until the service runs on several nodes.
 */
public interface TokenRevocationStore {

    /**
     * Rejects every access token carrying this {@code sid} until {@code until}
     * (the latest moment such a token could still be valid).
     */
    void revokeSession(String sessionId, Instant until);

    boolean isSessionRevoked(String sessionId);
}
