package com.hpms.service.monitoring;

import com.hpms.service.security.token.TokenRevocationStore;
import com.hpms.support.MutableClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
    @DisplayName("A live alert should wait while the replay of a connecting stream is running, so it cannot overtake it")
    void liveAlertWaitsForTheReplay() throws Exception {
        CountDownLatch replayStarted = new CountDownLatch(1);
        CountDownLatch finishReplay = new CountDownLatch(1);
        when(buffer.replay(anyCollection(), anyLong(), any())).thenAnswer(call -> {
            replayStarted.countDown();
            finishReplay.await(5, TimeUnit.SECONDS);
            return new AlertReplayBuffer.Replay(List.of(), true);
        });
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<?> connecting = threads.submit(() -> alertStreamHub.subscribe(
                    "usr_1", "ses_1", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(15)), 8L));
            assertThat(replayStarted.await(5, TimeUnit.SECONDS)).isTrue();

            // alert #10 is broadcast while the replay of alerts after #8 (for example #9) is still being sent
            Future<?> broadcasting = threads.submit(() -> alertStreamHub.broadcast("DEP_A", 10L, "CLINICAL_ALERT", "{}"));

            // it must not get past the connection's lock; otherwise #10 would go out first and #9 be skipped
            assertThatThrownBy(() -> broadcasting.get(300, TimeUnit.MILLISECONDS))
                    .isInstanceOf(TimeoutException.class);
            finishReplay.countDown();
            connecting.get(5, TimeUnit.SECONDS);
            broadcasting.get(5, TimeUnit.SECONDS);
        } finally {
            finishReplay.countDown();
            threads.shutdownNow();
        }
    }

    @Test
    @DisplayName("A buffer that cannot be read should not stop the stream from opening")
    void replayOutageStillOpens() {
        when(buffer.replay(anyCollection(), anyLong(),
                any())).thenThrow(new IllegalStateException("redis down"));

        alertStreamHub.subscribe("usr_1", "ses_1", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(15)), 5L);

        assertThat(alertStreamHub.openStreams()).isEqualTo(1);
    }

    @Test
    @DisplayName("Out-of-order alert ids are both delivered while duplicate ids are still skipped (IF-01)")
    void deliversOutOfOrderAlertsWithoutDroppingLowerId() {
        List<String> frames = new java.util.ArrayList<>();
        AlertStreamHub recordingHub = new AlertStreamHub(buffer, revocations, clock) {
            @Override
            protected org.springframework.web.servlet.mvc.method.annotation.SseEmitter createEmitter(long timeoutMillis) {
                return new org.springframework.web.servlet.mvc.method.annotation.SseEmitter(timeoutMillis) {
                    @Override
                    public void send(SseEventBuilder builder) {
                        StringBuilder sb = new StringBuilder();
                        builder.build().forEach(part -> sb.append(part.getData()));
                        frames.add(sb.toString());
                    }
                };
            }
        };

        recordingHub.subscribe("usr_1", "ses_1", List.of("DEP_A"), NOW.plus(Duration.ofMinutes(15)), null);

        // Higher id arrives before lower id from concurrent evaluation workers
        recordingHub.broadcast("DEP_A", 10L, "CLINICAL_ALERT", "{\"alertId\":\"ALT-10\"}");
        recordingHub.broadcast("DEP_A", 9L, "CLINICAL_ALERT", "{\"alertId\":\"ALT-9\"}");
        // Exact duplicate of id 10 must still be skipped
        recordingHub.broadcast("DEP_A", 10L, "CLINICAL_ALERT", "{\"alertId\":\"ALT-10\"}");

        long alt10Count = frames.stream().filter(f -> f.contains("ALT-10")).count();
        long alt9Count = frames.stream().filter(f -> f.contains("ALT-9")).count();
        assertThat(alt10Count).isEqualTo(1);
        assertThat(alt9Count).isEqualTo(1);
    }
}
