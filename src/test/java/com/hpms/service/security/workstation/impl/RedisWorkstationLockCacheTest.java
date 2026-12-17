package com.hpms.service.security.workstation.impl;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.RedisKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link RedisWorkstationLockCache}.
 */
@ExtendWith(MockitoExtension.class)
class RedisWorkstationLockCacheTest {

    private static final String KEY = RedisKeys.WORKSTATION_LOCK + "ses_1";

    @Mock private StringRedisTemplate redis;
    @Mock private ValueOperations<String, String> values;

    private RedisWorkstationLockCache cache;

    /** Builds the cache over a mocked Redis template. */
    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(values);
        cache = new RedisWorkstationLockCache(redis, Clock.fixed(Instant.parse("2026-12-13T10:00:00Z"), ZoneOffset.UTC));
    }

    /** Verifies the stored flags map to locked and unlocked. */
    @Test
    @DisplayName("Reads 1 as locked, 0 as unlocked and a missing key as a miss")
    void shouldReadCachedState() {
        when(values.get(KEY)).thenReturn("1", "0", null);

        assertThat(cache.find("ses_1")).contains(true);
        assertThat(cache.find("ses_1")).contains(false);
        assertThat(cache.find("ses_1")).isEmpty();
    }

    /** Verifies the state is written with the short cache lifetime. */
    @Test
    @DisplayName("Writes the state with the cache TTL")
    void shouldWriteWithTtl() {
        cache.put("ses_1", true);

        verify(values).set(KEY, "1", AuthConstants.WORKSTATION_LOCK_CACHE_TTL);
    }

    /** Verifies a state read from the database is written only when the key is missing. */
    @Test
    @DisplayName("Writes a state read from the database with set-if-absent and the cache TTL")
    void shouldWriteOnlyWhenAbsent() {
        cache.putIfAbsent("ses_1", false);

        verify(values).setIfAbsent(KEY, "0", AuthConstants.WORKSTATION_LOCK_CACHE_TTL);
        verifyNoMoreInteractions(values);
    }

    /** Verifies a Redis outage is a miss, never an unlocked answer. */
    @Test
    @DisplayName("Returns a miss when Redis is down so the caller reads the database")
    void shouldReturnMissWhenRedisDown() {
        when(values.get(KEY)).thenThrow(new RedisConnectionFailureException("down"));

        assertThat(cache.find("ses_1")).isEmpty();
    }

    /** Verifies a failed write does not break the request that changed the lock. */
    @Test
    @DisplayName("Ignores a failed write when Redis is down")
    void shouldIgnoreWriteFailure() {
        doThrow(new RedisConnectionFailureException("down"))
                .when(values).set(anyString(), anyString(), any(Duration.class));

        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new RedisConnectionFailureException("down"));

        assertThatCode(() -> cache.put("ses_1", false)).doesNotThrowAnyException();
        assertThatCode(() -> cache.putIfAbsent("ses_1", false)).doesNotThrowAnyException();
    }
}
