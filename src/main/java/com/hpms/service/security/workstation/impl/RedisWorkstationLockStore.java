package com.hpms.service.security.workstation.impl;

import com.hpms.constant.PropertyKeys;
import com.hpms.constant.RedisKeys;
import com.hpms.exception.AccountErrorCode;
import com.hpms.exception.AppException;
import com.hpms.service.security.workstation.WorkstationLockStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Redis-backed {@link WorkstationLockStore} shared across all backend instances.
 */
@Component
@ConditionalOnProperty(name = PropertyKeys.WORKSTATION_LOCK_STORE, havingValue = PropertyKeys.STORE_REDIS, matchIfMissing = true)
public class RedisWorkstationLockStore implements WorkstationLockStore {

    private static final Logger log = LoggerFactory.getLogger(RedisWorkstationLockStore.class);
    private static final Duration LOG_INTERVAL = Duration.ofSeconds(30);

    static final RedisScript<Long> INCREMENT_FAILURE = new DefaultRedisScript<>("""
            local attempts = redis.call('INCR', KEYS[1])
            redis.call('PEXPIRE', KEYS[1], ARGV[1])
            return attempts
            """, Long.class);

    private final StringRedisTemplate redis;
    private final Clock clock;
    private final AtomicLong lastErrorLoggedAtMillis = new AtomicLong();

    /** Creates a Redis store using the shared template and application clock. */
    public RedisWorkstationLockStore(StringRedisTemplate redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    /** Marks the session as locked in Redis until {@code until} and resets failed unlock attempts. */
    @Override
    public void lockSession(String sessionId, Instant until) {
        long ttlSeconds = Duration.between(clock.instant(), until).toSeconds() + 1;
        if (ttlSeconds <= 0) {
            return;
        }
        try {
            redis.opsForValue().set(lockKey(sessionId), "1", Duration.ofSeconds(ttlSeconds));
            redis.delete(failuresKey(sessionId));
        } catch (RuntimeException e) {
            throw unavailable("lock", e);
        }
    }

    /** Checks Redis for an active lock entry, failing open only for unlocked filter lookups during outages. */
    @Override
    public boolean isSessionLocked(String sessionId) {
        try {
            return Boolean.TRUE.equals(redis.hasKey(lockKey(sessionId)));
        } catch (RuntimeException e) {
            logUnavailable("lookup", e);
            return false;
        }
    }

    /** Reads the current consecutive failed unlock attempt count stored in Redis. */
    @Override
    public int getFailedUnlockAttempts(String sessionId) {
        try {
            String value = redis.opsForValue().get(failuresKey(sessionId));
            return value == null ? 0 : Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 0;
        } catch (RuntimeException e) {
            throw unavailable("read-failures", e);
        }
    }

    /** Atomically increments the unlock failure counter and refreshes its expiry in Redis. */
    @Override
    public int recordFailedUnlockAttempt(String sessionId, Duration ttl) {
        long ttlMillis = Math.max(1_000L, ttl.toMillis());
        try {
            Long attempts = redis.execute(INCREMENT_FAILURE,
                    List.of(failuresKey(sessionId)),
                    String.valueOf(ttlMillis));
            return attempts == null ? 1 : attempts.intValue();
        } catch (RuntimeException e) {
            throw unavailable("record-failure", e);
        }
    }

    /** Deletes both the lock key and failure counter key for {@code sessionId}. */
    @Override
    public void clearLock(String sessionId) {
        try {
            redis.delete(List.of(lockKey(sessionId), failuresKey(sessionId)));
        } catch (RuntimeException e) {
            logUnavailable("clear", e);
        }
    }

    /** Builds the Redis key holding the active lock marker for a session. */
    private static String lockKey(String sessionId) {
        return RedisKeys.WORKSTATION_LOCK + sessionId;
    }

    /** Builds the Redis key holding consecutive failed unlock counts for a session. */
    private static String failuresKey(String sessionId) {
        return RedisKeys.WORKSTATION_UNLOCK_FAILURES + sessionId;
    }

    /** Translates a Redis outage during critical lock/unlock mutations into HTTP 503. */
    private static AppException unavailable(String operation, RuntimeException e) {
        log.error("Workstation lock store unavailable during {} ({})", operation, e.getClass().getSimpleName());
        return new AppException(AccountErrorCode.RATE_LIMITER_UNAVAILABLE, e);
    }

    /** Rate-limits Redis outage error logs so request threads are not flooded. */
    private void logUnavailable(String operation, RuntimeException e) {
        long now = clock.millis();
        long last = lastErrorLoggedAtMillis.get();
        if (now - last >= LOG_INTERVAL.toMillis() && lastErrorLoggedAtMillis.compareAndSet(last, now)) {
            log.error("Workstation lock store unavailable during {}: {}", operation, e.toString());
        }
    }
}
