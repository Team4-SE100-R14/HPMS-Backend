package com.hpms.service.security.workstation.impl;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.PropertyKeys;
import com.hpms.constant.RedisKeys;
import com.hpms.service.security.workstation.WorkstationLockCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * {@link WorkstationLockCache} shared by every node through Redis.
 */
@Component
@ConditionalOnProperty(name = PropertyKeys.WORKSTATION_LOCK_CACHE, havingValue = PropertyKeys.STORE_REDIS,
        matchIfMissing = true)
public class RedisWorkstationLockCache implements WorkstationLockCache {

    private static final Logger log = LoggerFactory.getLogger(RedisWorkstationLockCache.class);
    private static final Duration LOG_INTERVAL = Duration.ofSeconds(30);
    private static final String LOCKED = "1";
    private static final String UNLOCKED = "0";

    private final StringRedisTemplate redis;
    private final Clock clock;
    private final AtomicLong lastErrorLoggedAtMillis = new AtomicLong();

    /** Creates the cache on the shared Redis template. */
    public RedisWorkstationLockCache(StringRedisTemplate redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    /** Reads the cached state; a Redis error counts as a miss. */
    @Override
    public Optional<Boolean> find(String sessionId) {
        try {
            String value = redis.opsForValue().get(keyOf(sessionId));
            return value == null ? Optional.empty() : Optional.of(LOCKED.equals(value));
        } catch (RuntimeException e) {
            logUnavailable("read", e);
            return Optional.empty();
        }
    }

    /** Writes the state with a short expiry; a Redis error is only logged. */
    @Override
    public void put(String sessionId, boolean locked) {
        try {
            redis.opsForValue().set(keyOf(sessionId), flagOf(locked), AuthConstants.WORKSTATION_LOCK_CACHE_TTL);
        } catch (RuntimeException e) {
            logUnavailable("write", e);
        }
    }

    /** Writes the state in one atomic step, only when the key does not exist; a Redis error is only logged. */
    @Override
    public void putIfAbsent(String sessionId, boolean locked) {
        try {
            redis.opsForValue().setIfAbsent(keyOf(sessionId), flagOf(locked),
                    AuthConstants.WORKSTATION_LOCK_CACHE_TTL);
        } catch (RuntimeException e) {
            logUnavailable("write", e);
        }
    }

    /** Converts the lock state to the flag stored in Redis. */
    private static String flagOf(boolean locked) {
        return locked ? LOCKED : UNLOCKED;
    }

    /** Builds the Redis key of a session. */
    private static String keyOf(String sessionId) {
        return RedisKeys.WORKSTATION_LOCK + sessionId;
    }

    /** Logs a Redis outage at most once every 30 seconds. */
    private void logUnavailable(String operation, RuntimeException e) {
        long now = clock.millis();
        long last = lastErrorLoggedAtMillis.get();
        if (now - last >= LOG_INTERVAL.toMillis() && lastErrorLoggedAtMillis.compareAndSet(last, now)) {
            log.warn("Workstation lock cache unavailable during {}, reading the database instead: {}",
                    operation, e.toString());
        }
    }
}
