package com.hpms.service.security.mfa.impl;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.PropertyKeys;
import com.hpms.constant.RedisKeys;
import com.hpms.exception.AccountErrorCode;
import com.hpms.exception.AppException;
import com.hpms.service.security.mfa.MfaSessionStore.PendingMfa;
import com.hpms.service.security.mfa.PendingMfaStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@link PendingMfaStore} shared by every node through Redis, so a login that is part-way through its second
 * factor survives a restart and can continue on any node. Each session is one hash,
 * {@code hpms:mfa-session:<sessionId>}, holding {@code userId}, {@code attempts}, {@code expiresAt} and, once
 * set up, {@code secret}. The hash is created together with its expiry ({@code AuthConstants.MFA_SESSION_TTL})
 * and Redis deletes it by itself afterwards. The secret is stored already encrypted (AES-256-GCM, by the
 * caller); Redis never sees it in clear.
 *
 * <p>Changing a session is only ever allowed on one that still exists, so every change is a Lua script that
 * checks and writes in a single step. Without that, a session expiring between the check and the write would
 * be silently re-created as a hash with no expiry, and a stale token could keep counting attempts forever.
 *
 * <p>Fails closed: without the state a login cannot continue safely, so when Redis cannot be reached the
 * request is refused (service unavailable).
 */
@Component
@ConditionalOnProperty(name = PropertyKeys.MFA_SESSION_STORE, havingValue = PropertyKeys.STORE_REDIS, matchIfMissing = true)
public class RedisPendingMfaStore implements PendingMfaStore {

    private static final String USER_ID = "userId";
    private static final String SECRET = "secret";
    private static final String ATTEMPTS = "attempts";
    private static final String EXPIRES_AT = "expiresAt";

    /** KEYS[1] session; ARGV[1] user id, ARGV[2] expiry (epoch millis), ARGV[3] time to live in millis. */
    static final RedisScript<Long> CREATE = new DefaultRedisScript<>("""
            redis.call('DEL', KEYS[1])
            redis.call('HSET', KEYS[1], 'userId', ARGV[1], 'attempts', '0', 'expiresAt', ARGV[2])
            redis.call('PEXPIRE', KEYS[1], ARGV[3])
            return 1
            """, Long.class);

    /** KEYS[1] session; ARGV[1] encrypted secret. Keeps the expiry; returns 0 when the session is gone. */
    static final RedisScript<Long> SAVE_SECRET = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 1 then
                redis.call('HSET', KEYS[1], 'secret', ARGV[1])
                return 1
            end
            return 0
            """, Long.class);

    /** KEYS[1] session. Returns the attempt count after counting, or -1 when the session is gone. */
    static final RedisScript<Long> INCREMENT_ATTEMPTS = new DefaultRedisScript<>("""
            if redis.call('EXISTS', KEYS[1]) == 1 then
                return redis.call('HINCRBY', KEYS[1], 'attempts', 1)
            end
            return -1
            """, Long.class);

    private static final Logger log = LoggerFactory.getLogger(RedisPendingMfaStore.class);

    private final StringRedisTemplate redis;
    private final Clock clock;

    public RedisPendingMfaStore(StringRedisTemplate redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    @Override
    public Instant create(String sessionId, String userId) {
        Instant expiresAt = clock.instant().plus(AuthConstants.MFA_SESSION_TTL);
        try {
            redis.execute(CREATE, List.of(RedisKeys.MFA_SESSION + sessionId),
                    userId,
                    String.valueOf(expiresAt.toEpochMilli()),
                    String.valueOf(AuthConstants.MFA_SESSION_TTL.toMillis()));
            return expiresAt;
        } catch (RuntimeException e) {
            throw unavailable("create", e);
        }
    }

    @Override
    public Optional<PendingMfa> find(String sessionId) {
        Map<Object, Object> fields;
        try {
            fields = redis.opsForHash().entries(RedisKeys.MFA_SESSION + sessionId);
        } catch (RuntimeException e) {
            throw unavailable("lookup", e);
        }
        if (fields == null || fields.isEmpty()) {
            return Optional.empty();
        }
        Object userId = fields.get(USER_ID);
        Object attempts = fields.get(ATTEMPTS);
        Object expiresAt = fields.get(EXPIRES_AT);
        if (userId == null || attempts == null || expiresAt == null) {
            return Optional.empty();
        }
        Instant expiry = Instant.ofEpochMilli(Long.parseLong(expiresAt.toString()));
        if (!clock.instant().isBefore(expiry)) {
            return Optional.empty();
        }
        Object secret = fields.get(SECRET);
        return Optional.of(new PendingMfa(
                userId.toString(),
                secret == null ? null : secret.toString(),
                Integer.parseInt(attempts.toString()),
                expiry));
    }

    @Override
    public void savePendingSecret(String sessionId, String encryptedSecret) {
        try {
            redis.execute(SAVE_SECRET, List.of(RedisKeys.MFA_SESSION + sessionId), encryptedSecret);
        } catch (RuntimeException e) {
            throw unavailable("save secret", e);
        }
    }

    @Override
    public int incrementAttempts(String sessionId) {
        try {
            Long attempts = redis.execute(INCREMENT_ATTEMPTS, List.of(RedisKeys.MFA_SESSION + sessionId));
            return attempts == null || attempts < 0 ? AuthConstants.MAX_MFA_ATTEMPTS : attempts.intValue();
        } catch (RuntimeException e) {
            throw unavailable("count attempt", e);
        }
    }

    @Override
    public void remove(String sessionId) {
        try {
            redis.delete(RedisKeys.MFA_SESSION + sessionId);
        } catch (RuntimeException e) {
            throw unavailable("remove", e);
        }
    }

    private static AppException unavailable(String operation, RuntimeException e) {
        log.error("Pending MFA store unavailable during {} ({}); refusing the request",
                operation, e.getClass().getSimpleName());
        return new AppException(AccountErrorCode.RATE_LIMITER_UNAVAILABLE, e);
    }
}
