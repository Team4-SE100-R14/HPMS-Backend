package com.hpms.service.security;

import com.hpms.util.AuthConstants;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory store for sessions waiting on the second factor (state {@code MFA_PENDING}).
 * Holds the not-yet-confirmed MFA secret (encrypted) and the wrong-code counter, keyed by the
 * {@code jti} of the mfa_pending token. Entries expire after {@code AuthConstants.MFA_SESSION_TTL}.
 */
@Component
public class MfaSessionStore {

    private static final int PURGE_THRESHOLD = 10_000;

    /** Snapshot of a pending session. */
    public record PendingMfa(String userId, String pendingSecretEncrypted, int attempts, Instant expiresAt) {
    }

    private final ConcurrentHashMap<String, PendingMfa> sessions = new ConcurrentHashMap<>();
    private final Clock clock;

    public MfaSessionStore(Clock clock) {
        this.clock = clock;
    }

    public Instant create(String sessionId, String userId) {
        Instant now = clock.instant();
        if (sessions.size() > PURGE_THRESHOLD) {
            sessions.values().removeIf(s -> !now.isBefore(s.expiresAt()));
        }
        Instant expiresAt = now.plus(AuthConstants.MFA_SESSION_TTL);
        sessions.put(sessionId, new PendingMfa(userId, null, 0, expiresAt));
        return expiresAt;
    }

    public Optional<PendingMfa> find(String sessionId) {
        PendingMfa pending = sessions.get(sessionId);
        if (pending == null) {
            return Optional.empty();
        }
        if (!clock.instant().isBefore(pending.expiresAt())) {
            sessions.remove(sessionId, pending);
            return Optional.empty();
        }
        return Optional.of(pending);
    }

    public void savePendingSecret(String sessionId, String encryptedSecret) {
        sessions.computeIfPresent(sessionId, (id, p) ->
                new PendingMfa(p.userId(), encryptedSecret, p.attempts(), p.expiresAt()));
    }

    /** @return the attempt count after incrementing */
    public int incrementAttempts(String sessionId) {
        PendingMfa updated = sessions.computeIfPresent(sessionId, (id, p) ->
                new PendingMfa(p.userId(), p.pendingSecretEncrypted(), p.attempts() + 1, p.expiresAt()));
        return updated == null ? AuthConstants.MAX_MFA_ATTEMPTS : updated.attempts();
    }

    public void remove(String sessionId) {
        sessions.remove(sessionId);
    }
}
