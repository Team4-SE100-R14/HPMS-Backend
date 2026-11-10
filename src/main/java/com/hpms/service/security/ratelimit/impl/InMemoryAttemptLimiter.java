package com.hpms.service.security.ratelimit.impl;

import com.hpms.constant.PropertyKeys;
import com.hpms.service.security.ratelimit.AttemptLimiter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Single-node {@link AttemptLimiter}, selected with {@code app.security.rate-limit-store=memory} (tests, or a
 * deployment without Redis). Counts are lost on restart and are not shared between nodes, so with several
 * nodes an attacker gets the limit once per node.
 */
@Component
@ConditionalOnProperty(name = PropertyKeys.RATE_LIMIT_STORE, havingValue = PropertyKeys.STORE_MEMORY)
public class InMemoryAttemptLimiter implements AttemptLimiter {

    private static final int PURGE_THRESHOLD = 10_000;

    private record Window(int count, Instant expiresAt) {
    }

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;

    public InMemoryAttemptLimiter(Clock clock) {
        this.clock = clock;
    }

    @Override
    public boolean tryAcquire(String key, int maxAttempts, Duration window) {
        Instant now = clock.instant();
        if (windows.size() > PURGE_THRESHOLD) {
            windows.values().removeIf(w -> !now.isBefore(w.expiresAt()));
        }
        Window updated = windows.compute(key, (k, current) ->
                current == null || !now.isBefore(current.expiresAt())
                        ? new Window(1, now.plus(window))
                        : new Window(current.count() + 1, current.expiresAt()));
        return updated.count() <= maxAttempts;
    }
}
