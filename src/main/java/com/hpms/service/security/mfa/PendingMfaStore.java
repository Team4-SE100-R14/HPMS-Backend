package com.hpms.service.security.mfa;

import com.hpms.service.security.mfa.MfaSessionStore.PendingMfa;
import com.hpms.service.security.mfa.impl.InMemoryPendingMfaStore;
import com.hpms.service.security.mfa.impl.RedisPendingMfaStore;

import java.time.Instant;
import java.util.Optional;

/**
 * Where a login waiting for its second factor ({@code MFA_PENDING}) is kept: who it belongs to, the
 * not-yet-confirmed MFA secret (already encrypted by the caller) and how many wrong codes were tried. Every
 * entry expires on its own after {@code AuthConstants.MFA_SESSION_TTL}. {@link MfaSessionStore} is the only
 * caller.
 *
 * <p>{@link RedisPendingMfaStore} shares the state between nodes and across restarts;
 * {@link InMemoryPendingMfaStore} keeps it in one process (selected with
 * {@code app.security.mfa-session-store=memory}).
 */
public interface PendingMfaStore {

    /** Opens a pending session and returns the moment it expires. */
    Instant create(String sessionId, String userId);

    /** The session, or empty when it never existed, expired or was removed. */
    Optional<PendingMfa> find(String sessionId);

    /** Attaches the encrypted secret to a session that still exists; does nothing for one that does not. */
    void savePendingSecret(String sessionId, String encryptedSecret);

    /**
     * Counts one more wrong-code attempt.
     *
     * @return the attempt count after counting; for a session that no longer exists, the maximum allowed
     *         number of attempts so that the caller treats it as used up
     * @throws com.hpms.exception.AppException if the state cannot be reached; the caller must then refuse the
     *         request
     */
    int incrementAttempts(String sessionId);

    /** Ends the session; a token for it cannot be used again. */
    void remove(String sessionId);
}
