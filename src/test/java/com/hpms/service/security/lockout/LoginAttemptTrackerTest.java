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
            assertThat(tracker.recordFailure("doctor_john", 5)).isFalse();
            assertThat(tracker.isLocked("doctor_john")).isFalse();
        }

        assertThat(tracker.recordFailure("doctor_john", 5)).isTrue();
        assertThat(tracker.isLocked("doctor_john")).isTrue();

        clock.advance(Duration.ofMinutes(14));
        assertThat(tracker.isLocked("doctor_john")).isTrue();
        clock.advance(Duration.ofMinutes(1));
        assertThat(tracker.isLocked("doctor_john")).isFalse();
    }

    @Test
    @DisplayName("The number of failures that lock is the one the caller gives, so a group can have a larger one")
    void shouldLockAtTheLimitOfTheCaller() {
        for (int i = 1; i <= 9; i++) {
            assertThat(tracker.recordFailure("staff_user", 10)).isFalse();
        }
        assertThat(tracker.isLocked("staff_user")).isFalse();

        assertThat(tracker.recordFailure("staff_user", 10)).isTrue();
        assertThat(tracker.isLocked("staff_user")).isTrue();
    }

    @Test
    @DisplayName("Should reset the counter on success so failures must be consecutive")
    void shouldResetCounter() {
        for (int i = 0; i < 4; i++) {
            tracker.recordFailure("nurse_mary", 5);
        }
        tracker.reset("nurse_mary");

        assertThat(tracker.recordFailure("nurse_mary", 5)).isFalse();
        assertThat(tracker.isLocked("nurse_mary")).isFalse();
    }

    @Test
    @DisplayName("Should forget stale failures after the lock window passes")
    void shouldExpireStaleFailures() {
        for (int i = 0; i < 4; i++) {
            tracker.recordFailure("tech_alex", 5);
        }
        clock.advance(Duration.ofMinutes(16));

        assertThat(tracker.recordFailure("tech_alex", 5)).isFalse();
    }

    @Test
    @DisplayName("Should treat usernames case-insensitively and independently")
    void shouldKeyByNormalizedUsername() {
        for (int i = 0; i < 5; i++) {
            tracker.recordFailure("Admin", 5);
        }

        assertThat(tracker.isLocked("admin ")).isTrue();
        assertThat(tracker.isLocked("someone_else")).isFalse();
    }
}
