package com.hpms.service.security.token.impl;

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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Runs against a real Redis (default {@code localhost:6379}, override with {@code REDIS_TEST_HOST} and
 * {@code REDIS_TEST_PORT}) and is skipped when none is reachable, e.g. {@code docker compose up -d redis}.
 */
class RedisTokenRevocationStoreRedisTest {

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

    private static RedisTokenRevocationStore store(LettuceConnectionFactory factory) {
        StringRedisTemplate template = new StringRedisTemplate(factory);
        template.afterPropertiesSet();
        return new RedisTokenRevocationStore(template, Clock.systemUTC());
    }

    @Test
    @DisplayName("Should revoke a session in a real Redis, with an expiry, and leave other sessions alone")
    void revokesAndExpires() {
        RedisTokenRevocationStore store = store(working);
        StringRedisTemplate template = new StringRedisTemplate(working);
        template.afterPropertiesSet();
        String revoked = "ses_it_" + UUID.randomUUID();
        String other = "ses_it_" + UUID.randomUUID();

        store.revokeSession(revoked, Instant.now().plus(Duration.ofMinutes(15)));

        assertThat(store.isSessionRevoked(revoked)).isTrue();
        assertThat(store.isSessionRevoked(other)).isFalse();
        Long ttl = template.getExpire(RedisKeys.REVOKED_SESSION + revoked, TimeUnit.SECONDS);
        assertThat(ttl).isBetween(800L, 901L);

        template.delete(RedisKeys.REVOKED_SESSION + revoked);
        assertThat(store.isSessionRevoked(revoked)).isFalse();
    }

    @Test
    @DisplayName("Should forget a revocation by itself once the covered tokens have expired")
    void entryDisappearsWhenTokensExpire() throws InterruptedException {
        RedisTokenRevocationStore store = store(working);
        String sessionId = "ses_it_" + UUID.randomUUID();

        store.revokeSession(sessionId, Instant.now().plusSeconds(1));
        assertThat(store.isSessionRevoked(sessionId)).isTrue();

        Thread.sleep(2500);

        assertThat(store.isSessionRevoked(sessionId)).isFalse();
    }

    @Test
    @DisplayName("Should keep the longer expiry when a shorter revocation arrives")
    void doesNotShorten() {
        RedisTokenRevocationStore store = store(working);
        StringRedisTemplate template = new StringRedisTemplate(working);
        template.afterPropertiesSet();
        String sessionId = "ses_it_" + UUID.randomUUID();

        store.revokeSession(sessionId, Instant.now().plus(Duration.ofMinutes(15)));
        store.revokeSession(sessionId, Instant.now().plusSeconds(30));

        assertThat(template.getExpire(RedisKeys.REVOKED_SESSION + sessionId, TimeUnit.SECONDS))
                .isGreaterThan(800L);
        template.delete(RedisKeys.REVOKED_SESSION + sessionId);
    }

    @Test
    @DisplayName("Should fail fast, not hang, when the Redis server cannot be reached")
    void failsFastWhenUnreachable() {
        RedisTokenRevocationStore store = store(unreachable);
        long start = System.nanoTime();

        boolean revoked = store.isSessionRevoked("ses_it_" + UUID.randomUUID());
        store.revokeSession("ses_it_" + UUID.randomUUID(), Instant.now().plus(Duration.ofMinutes(15)));

        assertThat(revoked).isFalse();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
    }
}
