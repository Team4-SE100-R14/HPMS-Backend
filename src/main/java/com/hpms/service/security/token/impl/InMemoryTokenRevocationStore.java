package com.hpms.service.security.token.impl;

import com.hpms.constant.PropertyKeys;
import com.hpms.service.security.token.TokenRevocationStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Single-node {@link TokenRevocationStore}, selected with {@code app.security.token-revocation-store=memory}
 * (tests, or a deployment without Redis). Entries disappear once the tokens they cover have expired
 * and are lost on restart; it must not be used when several nodes serve the same users.
 */
@Component
@ConditionalOnProperty(name = PropertyKeys.TOKEN_REVOCATION_STORE, havingValue = PropertyKeys.STORE_MEMORY)
public class InMemoryTokenRevocationStore implements TokenRevocationStore {

    private static final int PURGE_THRESHOLD = 10_000;

    private final ConcurrentHashMap<String, Instant> revokedUntil = new ConcurrentHashMap<>();
    private final Clock clock;

    public InMemoryTokenRevocationStore(Clock clock) {
        this.clock = clock;
    }

    @Override
    public void revokeSession(String sessionId, Instant until) {
        Instant now = clock.instant();
        if (revokedUntil.size() > PURGE_THRESHOLD) {
            revokedUntil.values().removeIf(expiry -> !now.isBefore(expiry));
        }
        revokedUntil.merge(sessionId, until, (current, candidate) -> candidate.isAfter(current) ? candidate : current);
    }

    @Override
    public boolean isSessionRevoked(String sessionId) {
        Instant until = revokedUntil.get(sessionId);
        if (until == null) {
            return false;
        }
        if (!clock.instant().isBefore(until)) {
            revokedUntil.remove(sessionId, until);
            return false;
        }
        return true;
    }
}
