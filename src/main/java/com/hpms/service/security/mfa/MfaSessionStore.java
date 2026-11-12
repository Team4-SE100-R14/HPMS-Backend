package com.hpms.service.security.mfa;

import com.hpms.service.security.mfa.impl.InMemoryPendingMfaStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * State of a login waiting on the second factor (state {@code MFA_PENDING}). Holds the not-yet-confirmed MFA
 * secret (encrypted) and the wrong-code counter, keyed by the {@code jti} of the mfa_pending token. Entries
 * expire after {@code AuthConstants.MFA_SESSION_TTL}.
 *
 * <p>The state itself lives in a {@link PendingMfaStore}: Redis by default, so a pending login survives a
 * restart and is visible to every node, or memory for a single node.
 */
@Component
public class MfaSessionStore {

    /** Snapshot of a pending session. */
    public record PendingMfa(String userId, String pendingSecretEncrypted, int attempts, Instant expiresAt) {
    }

    private final PendingMfaStore store;

    /** Store backed by the implementation selected with {@code app.security.mfa-session-store}. */
    @Autowired
    public MfaSessionStore(PendingMfaStore store) {
        this.store = store;
    }

    /** Stand-alone single-node store (unit tests, tools): sessions live in this object's memory. */
    public MfaSessionStore(Clock clock) {
        this(new InMemoryPendingMfaStore(clock));
    }

    public Instant create(String sessionId, String userId) {
        return store.create(sessionId, userId);
    }

    public Optional<PendingMfa> find(String sessionId) {
        return store.find(sessionId);
    }

    public void savePendingSecret(String sessionId, String encryptedSecret) {
        store.savePendingSecret(sessionId, encryptedSecret);
    }

    /** @return the attempt count after incrementing */
    public int incrementAttempts(String sessionId) {
        return store.incrementAttempts(sessionId);
    }

    public void remove(String sessionId) {
        store.remove(sessionId);
    }
}
