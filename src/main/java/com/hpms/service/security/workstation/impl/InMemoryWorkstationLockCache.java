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
        if (states.size() > PURGE_THRESHOLD) {
            states.values().removeIf(state -> !state.expiresAt().isAfter(now));
        }
        states.put(sessionId, new CachedState(locked, now.plus(AuthConstants.WORKSTATION_LOCK_CACHE_TTL)));
    }
}
