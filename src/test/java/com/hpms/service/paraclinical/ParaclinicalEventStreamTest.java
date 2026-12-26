package com.hpms.service.paraclinical;

import com.hpms.constant.AuthConstants;
import com.hpms.service.security.token.TokenRevocationStore;
import com.hpms.support.MutableClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ParaclinicalEventStreamTest {

    private static final Instant NOW = Instant.parse("2026-12-20T08:00:00Z");

    private final TokenRevocationStore revocations = mock(TokenRevocationStore.class);
    private final MutableClock clock = new MutableClock(NOW);
    private final ParaclinicalEventStream stream = new ParaclinicalEventStream(revocations, clock);

    @Test
    @DisplayName("Stream timeout matches access-token TTL instead of 30 minutes (IF-05)")
    void timeoutFollowsTokenLifetime() {
        SseEmitter defaultEmitter = stream.subscribe("usr_doc", "ses_1", null);
        assertThat(defaultEmitter.getTimeout()).isEqualTo(AuthConstants.ACCESS_TOKEN_TTL.toMillis());

        SseEmitter explicitEmitter = stream.subscribe("usr_doc", "ses_2", NOW.plusSeconds(420));
        assertThat(explicitEmitter.getTimeout()).isEqualTo(420_000L);
    }

    @Test
    @DisplayName("Expired or revoked sessions are closed during invalid-stream sweep, and workstation lock closes by sessionId")
    void closesExpiredRevokedAndLockedSessions() {
        stream.subscribe("usr_1", "ses_expired", NOW.plus(Duration.ofMinutes(5)));
        stream.subscribe("usr_2", "ses_revoked", NOW.plus(Duration.ofMinutes(15)));
        stream.subscribe("usr_3", "ses_locked", NOW.plus(Duration.ofMinutes(15)));
        stream.subscribe("usr_4", "ses_active", NOW.plus(Duration.ofMinutes(15)));
        when(revocations.isSessionRevoked("ses_revoked")).thenReturn(true);

        stream.closeInvalid(NOW.plus(Duration.ofMinutes(6)));
        assertThat(stream.openStreams()).isEqualTo(2);

        stream.closeSession("ses_locked");
        assertThat(stream.openStreams()).isEqualTo(1);
    }
}
