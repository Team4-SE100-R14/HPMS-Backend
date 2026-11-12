package com.hpms.service.security.token.impl;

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
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RedisTokenRevocationStoreTest {

    private static final String KEY = "hpms:revoked-session:ses_1";

    @Mock private StringRedisTemplate redis;
    @Mock private ValueOperations<String, String> values;

    private MutableClock clock;
    private RedisTokenRevocationStore store;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-11-03T08:00:00Z"));
        store = new RedisTokenRevocationStore(redis, clock);
        when(redis.opsForValue()).thenReturn(values);
    }

    @Test
    @DisplayName("Should store the revocation under a namespaced key that expires with the covered tokens")
    void storesWithTtl() {
        when(redis.getExpire(KEY, TimeUnit.SECONDS)).thenReturn(-2L);

        store.revokeSession("ses_1", clock.instant().plus(Duration.ofMinutes(15)));

        verify(values).set(KEY, "1", Duration.ofSeconds(15 * 60 + 1));
    }

    @Test
    @DisplayName("Should never shorten a revocation that already lasts longer")
    void doesNotShortenExistingRevocation() {
        when(redis.getExpire(KEY, TimeUnit.SECONDS)).thenReturn(900L);

        store.revokeSession("ses_1", clock.instant().plus(Duration.ofMinutes(1)));

        verify(values, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("Should extend a revocation that would end sooner than the new one")
    void extendsShorterRevocation() {
        when(redis.getExpire(KEY, TimeUnit.SECONDS)).thenReturn(30L);

        store.revokeSession("ses_1", clock.instant().plus(Duration.ofMinutes(15)));

        verify(values).set(eq(KEY), eq("1"), eq(Duration.ofSeconds(15 * 60 + 1)));
    }

    @Test
    @DisplayName("Should ignore a revocation whose tokens have already expired")
    void ignoresExpiredRevocation() {
        store.revokeSession("ses_1", clock.instant().minusSeconds(5));

        verify(redis, never()).opsForValue();
    }

    @Test
    @DisplayName("Should report a session as revoked only when its key exists")
    void looksUpTheKey() {
        when(redis.hasKey(KEY)).thenReturn(true);
        when(redis.hasKey("hpms:revoked-session:ses_2")).thenReturn(false);
        when(redis.hasKey("hpms:revoked-session:ses_3")).thenReturn(null);

        assertThat(store.isSessionRevoked("ses_1")).isTrue();
        assertThat(store.isSessionRevoked("ses_2")).isFalse();
        assertThat(store.isSessionRevoked("ses_3")).isFalse();
    }

    @Test
    @DisplayName("Should keep serving requests while Redis is down: lookups say not revoked, revocations are skipped")
    void failsOpenWhenRedisIsDown() {
        when(redis.hasKey(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        when(redis.getExpire(anyString(), any(TimeUnit.class)))
                .thenThrow(new RedisConnectionFailureException("down"));

        assertThat(store.isSessionRevoked("ses_1")).isFalse();
        assertThatCode(() -> store.revokeSession("ses_1", clock.instant().plus(Duration.ofMinutes(15))))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Should still try Redis on every call during an outage (only the log line is throttled)")
    void keepsTryingDuringOutage() {
        when(redis.hasKey(anyString())).thenThrow(new RedisConnectionFailureException("down"));

        store.isSessionRevoked("ses_1");
        store.isSessionRevoked("ses_2");
        clock.advance(Duration.ofMinutes(1));
        store.isSessionRevoked("ses_3");

        verify(redis, times(3)).hasKey(anyString());
    }
}
