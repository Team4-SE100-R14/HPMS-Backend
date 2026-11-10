package com.hpms.service.security.ratelimit.impl;

import com.hpms.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryAttemptLimiterTest {

    private static final Duration WINDOW = Duration.ofMinutes(15);

    private MutableClock clock;
    private InMemoryAttemptLimiter limiter;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-11-04T08:00:00Z"));
        limiter = new InMemoryAttemptLimiter(clock);
    }

    @Test
    @DisplayName("Should allow attempts up to the limit and refuse the next ones")
    void allowsUpToTheLimit() {
        for (int i = 1; i <= 5; i++) {
            assertThat(limiter.tryAcquire("code:A", 5, WINDOW)).as("attempt " + i).isTrue();
        }
        assertThat(limiter.tryAcquire("code:A", 5, WINDOW)).isFalse();
        assertThat(limiter.tryAcquire("code:A", 5, WINDOW)).isFalse();
    }

    @Test
    @DisplayName("Should count each key separately")
    void keysAreIndependent() {
        for (int i = 0; i < 5; i++) {
            limiter.tryAcquire("code:A", 5, WINDOW);
        }

        assertThat(limiter.tryAcquire("code:A", 5, WINDOW)).isFalse();
        assertThat(limiter.tryAcquire("code:B", 5, WINDOW)).isTrue();
    }

    @Test
    @DisplayName("Should start counting again once the window has ended, measured from the first attempt")
    void windowExpires() {
        for (int i = 0; i < 6; i++) {
            limiter.tryAcquire("code:A", 5, WINDOW);
        }
        clock.advance(WINDOW.minusSeconds(1));
        assertThat(limiter.tryAcquire("code:A", 5, WINDOW)).isFalse();

        clock.advance(Duration.ofSeconds(1));
        assertThat(limiter.tryAcquire("code:A", 5, WINDOW)).isTrue();
    }

    @Test
    @DisplayName("Later attempts should not extend the window")
    void attemptsDoNotExtendTheWindow() {
        limiter.tryAcquire("code:A", 2, WINDOW);
        clock.advance(Duration.ofMinutes(10));
        limiter.tryAcquire("code:A", 2, WINDOW);
        limiter.tryAcquire("code:A", 2, WINDOW);

        clock.advance(Duration.ofMinutes(5));

        assertThat(limiter.tryAcquire("code:A", 2, WINDOW)).isTrue();
    }
}
