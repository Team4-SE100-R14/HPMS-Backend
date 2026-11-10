package com.hpms.service.security.ratelimit.impl;

import com.hpms.exception.AppException;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RedisAttemptLimiterTest {

    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final String KEY = "hpms:attempts:code:A";

    @Mock private StringRedisTemplate redis;
    @Mock private ValueOperations<String, String> values;

    private RedisAttemptLimiter limiter;

    @BeforeEach
    void setUp() {
        limiter = new RedisAttemptLimiter(redis);
        when(redis.opsForValue()).thenReturn(values);
    }

    @Test
    @DisplayName("The first attempt should create the counter with its expiry and be allowed")
    void firstAttemptCreatesTheCounterWithAnExpiry() {
        when(values.increment(KEY)).thenReturn(1L);

        assertThat(limiter.tryAcquire("code:A", 5, WINDOW)).isTrue();

        verify(values).setIfAbsent(KEY, "0", WINDOW);
        verify(redis).expire(KEY, WINDOW);
    }

    @Test
    @DisplayName("Later attempts should only count, without touching the expiry")
    void laterAttemptsDoNotResetTheWindow() {
        when(values.increment(KEY)).thenReturn(3L);

        assertThat(limiter.tryAcquire("code:A", 5, WINDOW)).isTrue();

        verify(redis, never()).expire(anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("Should allow exactly the limit and refuse beyond it")
    void enforcesTheLimit() {
        when(values.increment(KEY)).thenReturn(5L, 6L, 7L);

        assertThat(limiter.tryAcquire("code:A", 5, WINDOW)).isTrue();
        assertThat(limiter.tryAcquire("code:A", 5, WINDOW)).isFalse();
        assertThat(limiter.tryAcquire("code:A", 5, WINDOW)).isFalse();
    }

    @Test
    @DisplayName("Should refuse the request, not wave it through, when Redis cannot be reached")
    void failsClosedWhenRedisIsDown() {
        when(values.increment(KEY)).thenThrow(new RedisConnectionFailureException("down"));

        assertThatThrownBy(() -> limiter.tryAcquire("code:A", 5, WINDOW))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("ACC_014"));
    }

    @Test
    @DisplayName("Should also fail closed when the counter cannot even be created")
    void failsClosedWhenTheCounterCannotBeCreated() {
        when(values.setIfAbsent(KEY, "0", WINDOW)).thenThrow(new RedisConnectionFailureException("down"));

        assertThatThrownBy(() -> limiter.tryAcquire("code:A", 5, WINDOW))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("ACC_014"));
    }
}
