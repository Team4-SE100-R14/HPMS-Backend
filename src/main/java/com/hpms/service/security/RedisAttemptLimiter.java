package com.hpms.service.security;

import com.hpms.exception.AccountErrorCode;
import com.hpms.exception.AppException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * {@link AttemptLimiter} shared by every node through Redis. Each key holds a counter that expires when its
 * window ends.
 *
 * <p>Unlike the token blocklist this one fails closed: it exists to stop guessing, so when Redis cannot be
 * reached the attempt is refused (service unavailable) instead of being allowed without counting.
 */
@Component
@ConditionalOnProperty(name = "app.security.rate-limit-store", havingValue = "redis", matchIfMissing = true)
public class RedisAttemptLimiter implements AttemptLimiter {

    static final String KEY_PREFIX = "hpms:attempts:";

    private static final Logger log = LoggerFactory.getLogger(RedisAttemptLimiter.class);

    private final StringRedisTemplate redis;

    public RedisAttemptLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public boolean tryAcquire(String key, int maxAttempts, Duration window) {
        String redisKey = KEY_PREFIX + key;
        try {
            // Created with its expiry in one atomic step, so a counter can never be left without one ...
            redis.opsForValue().setIfAbsent(redisKey, "0", window);
            Long attempts = redis.opsForValue().increment(redisKey);
            if (attempts != null && attempts == 1) {
                // ... except if it expired between the two calls above, which this covers.
                redis.expire(redisKey, window);
            }
            return attempts != null && attempts <= maxAttempts;
        } catch (RuntimeException e) {
            log.error("Attempt limiter unavailable, refusing the request: {}", e.toString());
            throw new AppException(AccountErrorCode.RATE_LIMITER_UNAVAILABLE, e);
        }
    }
}
