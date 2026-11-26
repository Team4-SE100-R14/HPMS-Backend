package com.hpms.service.monitoring;

import com.hpms.service.security.token.TokenRevocationStore;
import com.hpms.support.MutableClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AlertStreamHubTest {

    private static final Instant NOW = Instant.parse("2026-11-24T03:00:00Z");

    private final AlertReplayBuffer buffer = mock(AlertReplayBuffer.class);
    private final TokenRevocationStore revocations = mock(TokenRevocationStore.class);
    private final MutableClock clock = new MutableClock(NOW);
    private final AlertStreamHub hub = new AlertStreamHub(buffer, revocations, clock);

    @Test
    @DisplayName("A user should hold at most five streams: opening a sixth closes the oldest")
    void capsStreamsPerUser() {
        for (int i = 0; i < 6; i++) {
            hub.subscribe("usr_1", "ses_1", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(15)), null);
        }

        assertThat(hub.openStreams()).isEqualTo(5);
    }

    @Test
    @DisplayName("A stream should be closed once its token has expired")
    void closesExpiredStreams() {
        hub.subscribe("usr_1", "ses_1", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(15)), null);
        hub.subscribe("usr_2", "ses_2", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(30)), null);

        hub.closeInvalid(NOW.plus(Duration.ofMinutes(16)));

        assertThat(hub.openStreams()).isEqualTo(1);
    }

    @Test
    @DisplayName("A stream should be closed once its session is revoked, and others kept")
    void closesRevokedSessions() {
        hub.subscribe("usr_1", "ses_revoked", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(15)), null);
        hub.subscribe("usr_2", "ses_ok", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(15)), null);
        when(revocations.isSessionRevoked("ses_revoked")).thenReturn(true);

        hub.closeInvalid(NOW);

        assertThat(hub.openStreams()).isEqualTo(1);
    }

    @Test
    @DisplayName("A revocation store that cannot be reached should not close every stream")
    void revocationOutageKeepsStreams() {
        hub.subscribe("usr_1", "ses_1", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(15)), null);
        when(revocations.isSessionRevoked("ses_1")).thenThrow(new IllegalStateException("redis down"));

        hub.closeInvalid(NOW);

        assertThat(hub.openStreams()).isEqualTo(1);
    }

    @Test
    @DisplayName("A buffer that cannot be read should not stop the stream from opening")
    void replayOutageStillOpens() {
        when(buffer.replay(org.mockito.ArgumentMatchers.anyCollection(), org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.any())).thenThrow(new IllegalStateException("redis down"));

        hub.subscribe("usr_1", "ses_1", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(15)), 5L);

        assertThat(hub.openStreams()).isEqualTo(1);
    }
}
