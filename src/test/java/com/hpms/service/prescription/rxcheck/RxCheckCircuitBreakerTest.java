package com.hpms.service.prescription.rxcheck;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class RxCheckCircuitBreakerTest {

    private static final int FAILURE_THRESHOLD = 5;

    private final AdjustableClock clock = new AdjustableClock();
    private RxCheckCircuitBreaker breaker;

    @BeforeEach
    void setUp() {
        breaker = new RxCheckCircuitBreaker(new RxCheckProperties("https://rxcheck.test", "key", 2000, 2000,
                FAILURE_THRESHOLD, Duration.ofSeconds(30), Duration.ofSeconds(60), Duration.ofHours(24)), clock);
    }

    @Test
    @DisplayName("Four failures in a row keep the breaker closed, the fifth opens it")
    void opensAtTheThreshold() {
        failTimes(FAILURE_THRESHOLD - 1);
        assertThat(breaker.tryAcquireCall()).isTrue();

        breaker.recordFailure();

        assertThat(breaker.tryAcquireCall()).isFalse();
    }

    @Test
    @DisplayName("A success in between starts the count again")
    void successResetsTheCount() {
        failTimes(FAILURE_THRESHOLD - 1);
        breaker.recordSuccess();
        failTimes(FAILURE_THRESHOLD - 1);

        assertThat(breaker.tryAcquireCall()).isTrue();
    }

    @Test
    @DisplayName("After 30 seconds exactly one probe goes out, and its success closes the breaker")
    void successfulProbeCloses() {
        failTimes(FAILURE_THRESHOLD);
        clock.advance(Duration.ofSeconds(29));
        assertThat(breaker.tryAcquireCall()).isFalse();

        clock.advance(Duration.ofSeconds(1));
        assertThat(breaker.tryAcquireCall()).isTrue();
        assertThat(breaker.tryAcquireCall()).isFalse();

        breaker.recordSuccess();
        assertThat(breaker.tryAcquireCall()).isTrue();
        assertThat(breaker.tryAcquireCall()).isTrue();
    }

    @Test
    @DisplayName("A failed probe opens the breaker for another 30 seconds")
    void failedProbeOpensAgain() {
        failTimes(FAILURE_THRESHOLD);
        clock.advance(Duration.ofSeconds(30));
        assertThat(breaker.tryAcquireCall()).isTrue();

        breaker.recordFailure();

        clock.advance(Duration.ofSeconds(29));
        assertThat(breaker.tryAcquireCall()).isFalse();
        clock.advance(Duration.ofSeconds(1));
        assertThat(breaker.tryAcquireCall()).isTrue();
    }

    @Test
    @DisplayName("A late failure of a call that left earlier does not keep the breaker open longer")
    void lateFailureDoesNotExtend() {
        failTimes(FAILURE_THRESHOLD);
        clock.advance(Duration.ofSeconds(20));
        breaker.recordFailure();
        clock.advance(Duration.ofSeconds(10));

        assertThat(breaker.tryAcquireCall()).isTrue();
    }

    @Test
    @DisplayName("An abandoned probe leaves room for another one")
    void abandonedProbeIsReleased() {
        failTimes(FAILURE_THRESHOLD);
        clock.advance(Duration.ofSeconds(30));
        assertThat(breaker.tryAcquireCall()).isTrue();

        breaker.recordAbandoned();

        assertThat(breaker.tryAcquireCall()).isTrue();
    }

    @Test
    @DisplayName("A rate limit pauses calls for 60 seconds and leaves the failure count as it was")
    void rateLimitPauses() {
        failTimes(FAILURE_THRESHOLD - 1);
        breaker.recordRateLimited();
        clock.advance(Duration.ofSeconds(59));
        assertThat(breaker.tryAcquireCall()).isFalse();

        clock.advance(Duration.ofSeconds(1));
        assertThat(breaker.tryAcquireCall()).isTrue();
        breaker.recordFailure();
        assertThat(breaker.tryAcquireCall()).isFalse();
    }

    @Test
    @DisplayName("A rate limited probe is tried again after the pause")
    void rateLimitedProbeIsReleased() {
        failTimes(FAILURE_THRESHOLD);
        clock.advance(Duration.ofSeconds(30));
        assertThat(breaker.tryAcquireCall()).isTrue();

        breaker.recordRateLimited();
        assertThat(breaker.tryAcquireCall()).isFalse();

        clock.advance(Duration.ofSeconds(60));
        assertThat(breaker.tryAcquireCall()).isTrue();
        assertThat(breaker.tryAcquireCall()).isFalse();
    }

    private void failTimes(int times) {
        for (int i = 0; i < times; i++) {
            breaker.recordFailure();
        }
    }

    /** A clock that only moves when a test tells it to. */
    private static final class AdjustableClock extends Clock {

        private Instant now = Instant.parse("2026-12-19T08:00:00Z");

        private void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
