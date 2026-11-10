package com.hpms.service.security.mfa;

import com.hpms.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class MfaSessionStoreTest {

    private MutableClock clock;
    private MfaSessionStore store;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-11-03T08:00:00Z"));
        store = new MfaSessionStore(clock);
    }

    @Test
    @DisplayName("Should hold the pending secret and attempt counter until removed")
    void shouldStorePendingState() {
        store.create("s1", "usr_1");
        store.savePendingSecret("s1", "encrypted-secret");

        assertThat(store.incrementAttempts("s1")).isEqualTo(1);
        assertThat(store.incrementAttempts("s1")).isEqualTo(2);
        assertThat(store.find("s1")).hasValueSatisfying(pending -> {
            assertThat(pending.userId()).isEqualTo("usr_1");
            assertThat(pending.pendingSecretEncrypted()).isEqualTo("encrypted-secret");
            assertThat(pending.attempts()).isEqualTo(2);
        });

        store.remove("s1");
        assertThat(store.find("s1")).isEmpty();
    }

    @Test
    @DisplayName("Should expire sessions after 10 minutes")
    void shouldExpire() {
        store.create("s1", "usr_1");

        clock.advance(Duration.ofMinutes(9));
        assertThat(store.find("s1")).isPresent();
        clock.advance(Duration.ofMinutes(1));
        assertThat(store.find("s1")).isEmpty();
    }

    @Test
    @DisplayName("Should treat an unknown session as exhausted when counting attempts")
    void shouldExhaustUnknownSession() {
        assertThat(store.incrementAttempts("missing")).isGreaterThanOrEqualTo(3);
    }
}
