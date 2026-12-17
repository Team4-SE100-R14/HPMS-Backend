package com.hpms.service.security.workstation.impl;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.PropertyKeys;
import com.hpms.service.security.workstation.WorkstationLockCache;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Single-node {@link WorkstationLockCache} kept in the application's memory.
 */
@Component
@ConditionalOnProperty(name = PropertyKeys.WORKSTATION_LOCK_CACHE, havingValue = PropertyKeys.STORE_MEMORY)
public class InMemoryWorkstationLockCache implements WorkstationLockCache {

    private static final int PURGE_THRESHOLD = 10_000;

    private record CachedState(boolean locked, Instant expiresAt) {
    }

    private final ConcurrentHashMap<String, CachedState> states = new ConcurrentHashMap<>();
    private final Clock clock;

    /** Creates the cache on the application clock. */
    public InMemoryWorkstationLockCache(Clock clock) {
        this.clock = clock;
    }

    /** Returns the state while it has not expired. */
    @Override
    public Optional<Boolean> find(String sessionId) {
        CachedState state = states.get(sessionId);
        if (state == null || !state.expiresAt().isAfter(clock.instant())) {
            return Optional.empty();
        }
        return Optional.of(state.locked());
    }

    /** Stores the state for the cache lifetime. */
    @Override
    public void put(String sessionId, boolean locked) {
        Instant now = clock.instant();
        purgeExpiredStates(now);
        states.put(sessionId, stateFrom(locked, now));
    }

    /** Stores the state only when the session has none, or only an expired one. */
    @Override
    public void putIfAbsent(String sessionId, boolean locked) {
        Instant now = clock.instant();
        purgeExpiredStates(now);
        states.compute(sessionId, (id, current) ->
                current != null && current.expiresAt().isAfter(now) ? current : stateFrom(locked, now));
    }

    /** Drops expired states once the map has grown large. */
    private void purgeExpiredStates(Instant now) {
        if (states.size() > PURGE_THRESHOLD) {
            states.values().removeIf(state -> !state.expiresAt().isAfter(now));
        }
    }

    /** Builds a state that lives for the cache lifetime from now. */
    private static CachedState stateFrom(boolean locked, Instant now) {
        return new CachedState(locked, now.plus(AuthConstants.WORKSTATION_LOCK_CACHE_TTL));
    }
}
