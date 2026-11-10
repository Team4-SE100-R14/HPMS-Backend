package com.hpms.service.security.lockout.impl;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.PropertyKeys;
import com.hpms.constant.RedisKeys;
import com.hpms.exception.AccountErrorCode;
import com.hpms.exception.AppException;
import com.hpms.service.security.lockout.LoginAttemptStore;
import com.hpms.service.security.ratelimit.impl.RedisAttemptLimiter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * {@link LoginAttemptStore} shared by every node through Redis, so a lock survives a restart and applies
 * wherever the next attempt lands. Two keys per login name:
 * <ul>
 *   <li>{@code hpms:login-failures:<key>}: the consecutive-failure counter; every failure renews its expiry,
 *       so it disappears once {@code AuthConstants.LOCK_DURATION} has passed without a failure;</li>
 *   <li>{@code hpms:login-lock:<key>}: exists while the login name is locked, for exactly
 *       {@code AuthConstants.LOCK_DURATION} (never extended by later failures).</li>
 * </ul>
 * Recording a failure is one Lua script, so counting, renewing the expiry and taking the lock happen as a
 * single step: concurrent failures cannot skip the lock or lock twice.
 *
 * <p>Fails closed, like {@link RedisAttemptLimiter}: this exists to stop password guessing, so when Redis
 * cannot be reached the request is refused (service unavailable) instead of being let through uncounted.
 */
@Component
@ConditionalOnProperty(name = PropertyKeys.LOGIN_ATTEMPT_STORE, havingValue = PropertyKeys.STORE_REDIS, matchIfMissing = true)
public class RedisLoginAttemptStore implements LoginAttemptStore {

    /**
     * KEYS[1] failure counter, KEYS[2] lock; ARGV[1] failures that lock, ARGV[2] window in milliseconds.
     * Returns 1 when this failure took the lock (SET NX succeeds only for the first one), otherwise 0.
     */
    static final RedisScript<Long> RECORD_FAILURE = new DefaultRedisScript<>("""
            local failures = redis.call('INCR', KEYS[1])
            redis.call('PEXPIRE', KEYS[1], ARGV[2])
            if failures >= tonumber(ARGV[1]) and redis.call('SET', KEYS[2], '1', 'PX', ARGV[2], 'NX') then
                return 1
            end
            return 0
            """, Long.class);

    private static final Logger log = LoggerFactory.getLogger(RedisLoginAttemptStore.class);

    private final StringRedisTemplate redis;

    public RedisLoginAttemptStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public boolean isLocked(String key) {
        try {
            return Boolean.TRUE.equals(redis.hasKey(RedisKeys.LOGIN_LOCK + key));
        } catch (RuntimeException e) {
            throw unavailable("lookup", e);
        }
    }

    @Override
    public boolean recordFailure(String key) {
        try {
            Long locked = redis.execute(RECORD_FAILURE,
                    List.of(RedisKeys.LOGIN_FAILURES + key, RedisKeys.LOGIN_LOCK + key),
                    String.valueOf(AuthConstants.MAX_FAILED_LOGIN_ATTEMPTS),
                    String.valueOf(AuthConstants.LOCK_DURATION.toMillis()));
            return locked != null && locked == 1L;
        } catch (RuntimeException e) {
            throw unavailable("record", e);
        }
    }

    @Override
    public void reset(String key) {
        try {
            redis.delete(List.of(RedisKeys.LOGIN_FAILURES + key, RedisKeys.LOGIN_LOCK + key));
        } catch (RuntimeException e) {
            throw unavailable("reset", e);
        }
    }

    /** The key holds what the user typed, so only the failure type is logged, never the key or the message. */
    private static AppException unavailable(String operation, RuntimeException e) {
        log.error("Login attempt store unavailable during {} ({}); refusing the request",
                operation, e.getClass().getSimpleName());
        return new AppException(AccountErrorCode.RATE_LIMITER_UNAVAILABLE, e);
    }
}
