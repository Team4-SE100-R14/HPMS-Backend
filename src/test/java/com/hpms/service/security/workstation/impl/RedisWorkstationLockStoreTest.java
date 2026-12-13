package com.hpms.service.security.workstation.impl;

import com.hpms.exception.AccountErrorCode;
import com.hpms.exception.AppException;
import com.hpms.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link RedisWorkstationLockStore}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RedisWorkstationLockStoreTest {

    private static final String LOCK_KEY = "hpms:workstation-lock:ses_1";
    private static final String FAIL_KEY = "hpms:workstation-unlock-failures:ses_1";

    @Mock private StringRedisTemplate redis;
    @Mock private ValueOperations<String, String> values;

    private MutableClock clock;
    private RedisWorkstationLockStore store;

    /** Sets up mocked Redis operations and fixed clock. */
    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-13T10:00:00Z"));
        store = new RedisWorkstationLockStore(redis, clock);
        when(redis.opsForValue()).thenReturn(values);
    }

    /** Verifies lock creation writes the lock key with TTL and clears prior failures. */
    @Test
    @DisplayName("Stores lock flag with remaining TTL and resets prior failures")
    void shouldStoreLockInRedis() {
        store.lockSession("ses_1", clock.instant().plus(Duration.ofMinutes(15)));

        verify(values).set(LOCK_KEY, "1", Duration.ofSeconds(15 * 60 + 1));
        verify(redis).delete(FAIL_KEY);
    }

    /** Verifies atomic Lua script invocation when recording unlock failures. */
    @Test
    @DisplayName("Executes atomic failure script and returns updated attempt count")
    void shouldIncrementUnlockFailuresAtomically() {
        when(redis.execute(eq(RedisWorkstationLockStore.INCREMENT_FAILURE),
                eq(List.of(FAIL_KEY)), eq("60000"))).thenReturn(5L);

        int count = store.recordFailedUnlockAttempt("ses_1", Duration.ofMinutes(1));

        assertThat(count).isEqualTo(5);
    }

    /** Verifies Redis outage during unlock failure counting fails closed with HTTP 503 error. */
    @Test
    @DisplayName("Fails closed when Redis is unavailable while recording unlock failures")
    void shouldFailClosedWhenRedisUnavailableOnFailureRecord() {
        when(redis.execute(any(), anyList(), any(Object[].class)))
                .thenThrow(new RedisConnectionFailureException("down"));

        assertThatThrownBy(() -> store.recordFailedUnlockAttempt("ses_1", Duration.ofMinutes(5)))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AccountErrorCode.RATE_LIMITER_UNAVAILABLE.code()));
    }
}
