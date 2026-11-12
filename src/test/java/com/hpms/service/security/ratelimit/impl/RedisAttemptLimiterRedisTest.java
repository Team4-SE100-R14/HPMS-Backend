package com.hpms.service.security.ratelimit.impl;

import com.hpms.constant.RedisKeys;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Runs against a real Redis (default {@code localhost:6379}, override with {@code REDIS_TEST_HOST} and
 * {@code REDIS_TEST_PORT}) and is skipped when none is reachable, e.g. {@code docker compose up -d redis}.
 */
class RedisAttemptLimiterRedisTest {

    private static final String HOST = System.getenv().getOrDefault("REDIS_TEST_HOST", "localhost");
    private static final int PORT = Integer.parseInt(System.getenv().getOrDefault("REDIS_TEST_PORT", "6379"));

    private static LettuceConnectionFactory working;
    private static LettuceConnectionFactory unreachable;

    @BeforeAll
    static void connect() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(HOST, PORT), 300);
        } catch (Exception e) {
            assumeTrue(false, "No Redis reachable at " + HOST + ":" + PORT);
        }
        working = factory(HOST, PORT);
        unreachable = factory("localhost", 1);
    }

    @AfterAll
    static void disconnect() {
        if (working != null) {
            working.destroy();
        }
        if (unreachable != null) {
            unreachable.destroy();
        }
    }

    private static LettuceConnectionFactory factory(String host, int port) {
        LettuceClientConfiguration client = LettuceClientConfiguration.builder()
                .commandTimeout(Duration.ofMillis(500)).build();
        LettuceConnectionFactory factory =
                new LettuceConnectionFactory(new RedisStandaloneConfiguration(host, port), client);
        factory.afterPropertiesSet();
        return factory;
    }

    private static StringRedisTemplate template(LettuceConnectionFactory factory) {
        StringRedisTemplate template = new StringRedisTemplate(factory);
        template.afterPropertiesSet();
        return template;
    }

    @Test
    @DisplayName("Should allow the limit, refuse beyond it, keep keys apart and leave an expiry on the counter")
    void countsInARealRedis() {
        RedisAttemptLimiter limiter = new RedisAttemptLimiter(template(working));
        String key = "it:" + UUID.randomUUID();

        for (int i = 1; i <= 5; i++) {
            assertThat(limiter.tryAcquire(key, 5, Duration.ofMinutes(15))).as("attempt " + i).isTrue();
        }
        assertThat(limiter.tryAcquire(key, 5, Duration.ofMinutes(15))).isFalse();
        assertThat(limiter.tryAcquire("it:" + UUID.randomUUID(), 5, Duration.ofMinutes(15))).isTrue();

        Long ttl = template(working).getExpire(RedisKeys.ATTEMPTS + key, TimeUnit.SECONDS);
        assertThat(ttl).isBetween(800L, 900L);
        template(working).delete(RedisKeys.ATTEMPTS + key);
    }

    @Test
    @DisplayName("Should start a new window by itself once the old one has ended")
    void windowEndsByItself() throws InterruptedException {
        RedisAttemptLimiter limiter = new RedisAttemptLimiter(template(working));
        String key = "it:" + UUID.randomUUID();

        assertThat(limiter.tryAcquire(key, 1, Duration.ofSeconds(1))).isTrue();
        assertThat(limiter.tryAcquire(key, 1, Duration.ofSeconds(1))).isFalse();

        Thread.sleep(2500);

        assertThat(limiter.tryAcquire(key, 1, Duration.ofSeconds(1))).isTrue();
    }

    @Test
    @DisplayName("Should refuse quickly, not hang, when the Redis server cannot be reached")
    void failsClosedFastWhenUnreachable() {
        RedisAttemptLimiter limiter = new RedisAttemptLimiter(template(unreachable));
        long start = System.nanoTime();

        assertThatThrownBy(() -> limiter.tryAcquire("it:" + UUID.randomUUID(), 5, Duration.ofMinutes(15)))
                .hasMessageContaining("tạm thời không thể");

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
    }
}
