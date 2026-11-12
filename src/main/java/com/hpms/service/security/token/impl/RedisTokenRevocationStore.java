package com.hpms.service.security.token.impl;

import com.hpms.constant.PropertyKeys;
import com.hpms.constant.RedisKeys;
import com.hpms.service.security.token.TokenRevocationStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * {@link TokenRevocationStore} shared by every node through Redis. Each revoked session is one key
 * that expires on its own when the access tokens it covers do.
 *
 * <p>Redis is a cache of revocations, not their source of truth: refresh tokens are revoked in the
 * {@code session} table. So an outage must not take the API down. While Redis is unreachable a
 * lookup answers "not revoked" and a revocation is skipped, both logged as errors; the cost is that
 * an access token revoked during the outage keeps working until it expires (at most 15 minutes).
 */
@Component
@ConditionalOnProperty(name = PropertyKeys.TOKEN_REVOCATION_STORE, havingValue = PropertyKeys.STORE_REDIS, matchIfMissing = true)
public class RedisTokenRevocationStore implements TokenRevocationStore {

    private static final Logger log = LoggerFactory.getLogger(RedisTokenRevocationStore.class);
    private static final Duration LOG_INTERVAL = Duration.ofSeconds(30);

    private final StringRedisTemplate redis;
    private final Clock clock;
    private final AtomicLong lastErrorLoggedAtMillis = new AtomicLong();

    public RedisTokenRevocationStore(StringRedisTemplate redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    @Override
    public void revokeSession(String sessionId, Instant until) {
        long ttlSeconds = Duration.between(clock.instant(), until).toSeconds() + 1;
        if (ttlSeconds <= 0) {
            return;
        }
        String key = RedisKeys.REVOKED_SESSION + sessionId;
        try {
            // Never shorten an existing revocation.
            Long remaining = redis.getExpire(key, TimeUnit.SECONDS);
            if (remaining != null && remaining >= ttlSeconds) {
                return;
            }
            redis.opsForValue().set(key, "1", Duration.ofSeconds(ttlSeconds));
        } catch (RuntimeException e) {
            logUnavailable("revoke", e);
        }
    }

    @Override
    public boolean isSessionRevoked(String sessionId) {
        try {
            return Boolean.TRUE.equals(redis.hasKey(RedisKeys.REVOKED_SESSION + sessionId));
        } catch (RuntimeException e) {
            logUnavailable("lookup", e);
            return false;
        }
    }

    /** Logs at most once per interval, so an outage does not write a line for every request. */
    private void logUnavailable(String operation, RuntimeException e) {
        long now = clock.millis();
        long last = lastErrorLoggedAtMillis.get();
        if (now - last >= LOG_INTERVAL.toMillis() && lastErrorLoggedAtMillis.compareAndSet(last, now)) {
            log.error("Token revocation store unavailable during {}; revoked access tokens are not enforced "
                    + "until Redis is back: {}", operation, e.toString());
        }
    }
}
