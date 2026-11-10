package com.hpms.service.security.mfa.impl;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.PropertyKeys;
import com.hpms.service.security.mfa.MfaSessionStore.PendingMfa;
import com.hpms.service.security.mfa.PendingMfaStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Single-node {@link PendingMfaStore}, selected with {@code app.security.mfa-session-store=memory} (tests, or a
 * deployment without Redis). Sessions are lost on restart, and a request that reaches another node cannot see
 * them.
 */
@Component
@ConditionalOnProperty(name = PropertyKeys.MFA_SESSION_STORE, havingValue = PropertyKeys.STORE_MEMORY)
public class InMemoryPendingMfaStore implements PendingMfaStore {

    private static final int PURGE_THRESHOLD = 10_000;

    private final ConcurrentHashMap<String, PendingMfa> sessions = new ConcurrentHashMap<>();
    private final Clock clock;

    public InMemoryPendingMfaStore(Clock clock) {
        this.clock = clock;
    }

    @Override
    public Instant create(String sessionId, String userId) {
        Instant now = clock.instant();
        if (sessions.size() > PURGE_THRESHOLD) {
            sessions.values().removeIf(s -> !now.isBefore(s.expiresAt()));
        }
        Instant expiresAt = now.plus(AuthConstants.MFA_SESSION_TTL);
        sessions.put(sessionId, new PendingMfa(userId, null, 0, expiresAt));
        return expiresAt;
    }

    @Override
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

    @Override
    public void savePendingSecret(String sessionId, String encryptedSecret) {
        sessions.computeIfPresent(sessionId, (id, p) ->
                new PendingMfa(p.userId(), encryptedSecret, p.attempts(), p.expiresAt()));
    }

    @Override
    public int incrementAttempts(String sessionId) {
        PendingMfa updated = sessions.computeIfPresent(sessionId, (id, p) ->
                new PendingMfa(p.userId(), p.pendingSecretEncrypted(), p.attempts() + 1, p.expiresAt()));
        return updated == null ? AuthConstants.MAX_MFA_ATTEMPTS : updated.attempts();
    }

    @Override
    public void remove(String sessionId) {
        sessions.remove(sessionId);
    }
}
