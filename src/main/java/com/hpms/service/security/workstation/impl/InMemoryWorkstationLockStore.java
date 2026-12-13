package com.hpms.service.security.workstation.impl;

import com.hpms.constant.PropertyKeys;
import com.hpms.service.security.workstation.WorkstationLockStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory single-node {@link WorkstationLockStore} for tests and non-Redis environments.
 */
@Component
@ConditionalOnProperty(name = PropertyKeys.WORKSTATION_LOCK_STORE, havingValue = PropertyKeys.STORE_MEMORY)
public class InMemoryWorkstationLockStore implements WorkstationLockStore {

    private static final int PURGE_THRESHOLD = 10_000;

    private record LockState(boolean locked, int failedAttempts, Instant expiresAt) {
    }

    private final ConcurrentHashMap<String, LockState> states = new ConcurrentHashMap<>();
    private final Clock clock;

    /** Creates an in-memory store backed by the given clock. */
    public InMemoryWorkstationLockStore(Clock clock) {
        this.clock = clock;
    }

    /** Marks the session as locked until {@code until} and resets failed unlock attempts. */
    @Override
    public void lockSession(String sessionId, Instant until) {
        Instant now = clock.instant();
        if (!now.isBefore(until)) {
            return;
        }
        purgeExpired(now);
        states.put(sessionId, new LockState(true, 0, until));
    }

    /** Returns whether the session has a non-expired lock entry in memory. */
    @Override
    public boolean isSessionLocked(String sessionId) {
        LockState state = activeState(sessionId);
        return state != null && state.locked();
    }

    /** Returns the recorded consecutive failed unlock attempts for an active entry. */
    @Override
    public int getFailedUnlockAttempts(String sessionId) {
        LockState state = activeState(sessionId);
        return state == null ? 0 : state.failedAttempts();
    }

    /** Increments and stores the failed unlock count for {@code sessionId}. */
    @Override
    public int recordFailedUnlockAttempt(String sessionId, Duration ttl) {
        Instant now = clock.instant();
        purgeExpired(now);
        Instant nextExpiry = now.plus(ttl);
        LockState updated = states.compute(sessionId, (key, current) -> {
            if (current == null || !now.isBefore(current.expiresAt())) {
                return new LockState(true, 1, nextExpiry);
            }
            return new LockState(current.locked(), current.failedAttempts() + 1, nextExpiry);
        });
        return updated.failedAttempts();
    }

    /** Clears all lock and failure state for {@code sessionId}. */
    @Override
    public void clearLock(String sessionId) {
        states.remove(sessionId);
    }

    /** Returns the state entry if present and not expired, evicting expired entries lazily. */
    private LockState activeState(String sessionId) {
        LockState state = states.get(sessionId);
        if (state == null) {
            return null;
        }
        if (!clock.instant().isBefore(state.expiresAt())) {
            states.remove(sessionId, state);
            return null;
        }
        return state;
    }

    /** Reclaims expired entries when the in-memory map grows past the threshold. */
    private void purgeExpired(Instant now) {
        if (states.size() > PURGE_THRESHOLD) {
            states.values().removeIf(state -> !now.isBefore(state.expiresAt()));
        }
    }
}
