package com.hpms.service.security.workstation.impl;

import com.hpms.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link InMemoryWorkstationLockStore}.
 */
class InMemoryWorkstationLockStoreTest {

    private MutableClock clock;
    private InMemoryWorkstationLockStore store;

    /** Initializes a clean in-memory store with a controllable clock. */
    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-13T10:00:00Z"));
        store = new InMemoryWorkstationLockStore(clock);
    }

    /** Verifies that locking activates the session, clears prior failures, and expires cleanly. */
    @Test
    @DisplayName("Locks until expiry and clears previous unlock failure count")
    void shouldLockUntilExpiry() {
        store.recordFailedUnlockAttempt("ses_1", Duration.ofMinutes(30));
        assertThat(store.getFailedUnlockAttempts("ses_1")).isEqualTo(1);

        store.lockSession("ses_1", clock.instant().plus(Duration.ofMinutes(10)));

        assertThat(store.isSessionLocked("ses_1")).isTrue();
        assertThat(store.getFailedUnlockAttempts("ses_1")).isZero();

        clock.advance(Duration.ofMinutes(11));

        assertThat(store.isSessionLocked("ses_1")).isFalse();
        assertThat(store.getFailedUnlockAttempts("ses_1")).isZero();
    }

    /** Verifies consecutive failure increments and complete cleanup via clearLock. */
    @Test
    @DisplayName("Increments failed unlock attempts and clears state on unlock")
    void shouldCountFailuresAndClearLock() {
        store.lockSession("ses_1", clock.instant().plus(Duration.ofDays(1)));

        assertThat(store.recordFailedUnlockAttempt("ses_1", Duration.ofDays(1))).isEqualTo(1);
        assertThat(store.recordFailedUnlockAttempt("ses_1", Duration.ofDays(1))).isEqualTo(2);
        assertThat(store.getFailedUnlockAttempts("ses_1")).isEqualTo(2);

        store.clearLock("ses_1");

        assertThat(store.isSessionLocked("ses_1")).isFalse();
        assertThat(store.getFailedUnlockAttempts("ses_1")).isZero();
    }
}
