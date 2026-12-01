package com.hpms.service.monitoring;

import com.hpms.service.security.token.TokenRevocationStore;
import com.hpms.support.MutableClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AlertStreamHubTest {

    private static final Instant NOW = Instant.parse("2026-11-24T03:00:00Z");

    private final AlertReplayBuffer buffer = mock(AlertReplayBuffer.class);
    private final TokenRevocationStore revocations = mock(TokenRevocationStore.class);
    private final MutableClock clock = new MutableClock(NOW);
    private final AlertStreamHub alertStreamHub = new AlertStreamHub(buffer, revocations, clock);

    @Test
    @DisplayName("A user should hold at most five streams: opening a sixth closes the oldest")
    void capsStreamsPerUser() {
        for (int i = 0; i < 6; i++) {
            alertStreamHub.subscribe("usr_1", "ses_1", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(15)), null);
        }

        assertThat(alertStreamHub.openStreams()).isEqualTo(5);
    }

    @Test
    @DisplayName("A stream should be closed once its token has expired")
    void closesExpiredStreams() {
        alertStreamHub.subscribe("usr_1", "ses_1", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(15)), null);
        alertStreamHub.subscribe("usr_2", "ses_2", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(30)), null);

        alertStreamHub.closeInvalid(NOW.plus(Duration.ofMinutes(16)));

        assertThat(alertStreamHub.openStreams()).isEqualTo(1);
    }

    @Test
    @DisplayName("A stream should be closed once its session is revoked, and others kept")
    void closesRevokedSessions() {
        alertStreamHub.subscribe("usr_1", "ses_revoked", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(15)), null);
        alertStreamHub.subscribe("usr_2", "ses_ok", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(15)), null);
        when(revocations.isSessionRevoked("ses_revoked")).thenReturn(true);

        alertStreamHub.closeInvalid(NOW);

        assertThat(alertStreamHub.openStreams()).isEqualTo(1);
    }

    @Test
    @DisplayName("A revocation store that cannot be reached should not close every stream")
    void revocationOutageKeepsStreams() {
        alertStreamHub.subscribe("usr_1", "ses_1", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(15)), null);
        when(revocations.isSessionRevoked("ses_1")).thenThrow(new IllegalStateException("redis down"));

        alertStreamHub.closeInvalid(NOW);

        assertThat(alertStreamHub.openStreams()).isEqualTo(1);
    }

    @Test
    @DisplayName("A buffer that cannot be read should not stop the stream from opening")
    void replayOutageStillOpens() {
        when(buffer.replay(anyCollection(), anyLong(),
                any())).thenThrow(new IllegalStateException("redis down"));

        alertStreamHub.subscribe("usr_1", "ses_1", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(15)), 5L);

        assertThat(alertStreamHub.openStreams()).isEqualTo(1);
    }
}
