package com.hpms.service.security.lockout;

import com.hpms.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class LoginAttemptTrackerTest {

    private MutableClock clock;
    private LoginAttemptTracker tracker;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-11-03T08:00:00Z"));
        tracker = new LoginAttemptTracker(clock);
    }

    @Test
    @DisplayName("Should lock on the 5th consecutive failure and unlock after 15 minutes")
    void shouldLockAfterFiveFailuresThenUnlock() {
        for (int i = 1; i <= 4; i++) {
            assertThat(tracker.recordFailure("doctor_john")).isFalse();
            assertThat(tracker.isLocked("doctor_john")).isFalse();
        }

        assertThat(tracker.recordFailure("doctor_john")).isTrue();
        assertThat(tracker.isLocked("doctor_john")).isTrue();

        clock.advance(Duration.ofMinutes(14));
        assertThat(tracker.isLocked("doctor_john")).isTrue();
        clock.advance(Duration.ofMinutes(1));
        assertThat(tracker.isLocked("doctor_john")).isFalse();
    }

    @Test
    @DisplayName("Should reset the counter on success so failures must be consecutive")
    void shouldResetCounter() {
        for (int i = 0; i < 4; i++) {
            tracker.recordFailure("nurse_mary");
        }
        tracker.reset("nurse_mary");

        assertThat(tracker.recordFailure("nurse_mary")).isFalse();
        assertThat(tracker.isLocked("nurse_mary")).isFalse();
    }

    @Test
    @DisplayName("Should forget stale failures after the lock window passes")
    void shouldExpireStaleFailures() {
        for (int i = 0; i < 4; i++) {
            tracker.recordFailure("tech_alex");
        }
        clock.advance(Duration.ofMinutes(16));

        assertThat(tracker.recordFailure("tech_alex")).isFalse();
    }

    @Test
    @DisplayName("Should treat usernames case-insensitively and independently")
    void shouldKeyByNormalizedUsername() {
        for (int i = 0; i < 5; i++) {
            tracker.recordFailure("Admin");
        }

        assertThat(tracker.isLocked("admin ")).isTrue();
        assertThat(tracker.isLocked("someone_else")).isFalse();
    }
}
