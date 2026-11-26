package com.hpms.integration.monitoring;

import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.service.monitoring.AlertReplayBuffer;
import com.hpms.service.monitoring.AlertReplayBuffer.BufferedEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The replay buffer on its own, against a real Redis: its window (5 minutes or 500 events per ward), the per-ward
 * separation, and how it tells a complete replay from one that may be missing alerts.
 */
class AlertReplayBufferIntegrationTest extends AbstractIntegrationTest {

    private static final Instant NOW = Instant.now();

    @Autowired private AlertReplayBuffer buffer;

    @Test
    @DisplayName("The counter should hand out 1, 2, 3 and never repeat")
    void counts() {
        assertThat(buffer.nextSequence()).isEqualTo(1);
        assertThat(buffer.nextSequence()).isEqualTo(2);
        assertThat(buffer.nextSequence()).isEqualTo(3);
    }

    @Test
    @DisplayName("A ward should keep only its last 500 events, and tell a client that asks before them that it may have missed some")
    void keepsTheLast500() {
        for (long id = 1; id <= 501; id++) {
            buffer.append("DEP_A", id, "{\"n\":" + id + "}", NOW);
        }

        var replay = buffer.replay(List.of("DEP_A"), 0, NOW);

        assertThat(replay.events()).hasSize(500);
        assertThat(replay.events().getFirst().sequence()).isEqualTo(2);
        assertThat(replay.events().getLast().sequence()).isEqualTo(501);
        assertThat(replay.complete()).as("event 1 left the buffer, so a client before it may have missed it").isFalse();
    }

    @Test
    @DisplayName("Events older than five minutes should be dropped when the next one is appended")
    void dropsOldEvents() {
        buffer.append("DEP_A", 1, "{\"n\":1}", NOW.minus(Duration.ofMinutes(6)));
        buffer.append("DEP_A", 2, "{\"n\":2}", NOW.minus(Duration.ofMinutes(4)));
        buffer.append("DEP_A", 3, "{\"n\":3}", NOW);

        var replay = buffer.replay(List.of("DEP_A"), 0, NOW);

        assertThat(replay.events()).extracting(BufferedEvent::sequence).containsExactly(2L, 3L);
        assertThat(replay.complete()).isFalse();
    }

    @Test
    @DisplayName("An event that aged out since it was written should not be replayed even before the next append")
    void ignoresAgedOutEventsOnRead() {
        buffer.append("DEP_A", 1, "{\"n\":1}", NOW.minus(Duration.ofMinutes(6)));
        buffer.append("DEP_A", 2, "{\"n\":2}", NOW);
        // nothing appended since: read as if it were six minutes later than the second append
        var replay = buffer.replay(List.of("DEP_A"), 0, NOW.plus(Duration.ofMinutes(4)));

        assertThat(replay.events()).extracting(BufferedEvent::sequence).containsExactly(2L);
    }

    @Test
    @DisplayName("A replay across wards should be one list in id order, and only of the wards asked for")
    void mergesWardsInOrder() {
        buffer.append("DEP_A", 1, "{\"n\":1}", NOW);
        buffer.append("DEP_B", 2, "{\"n\":2}", NOW);
        buffer.append("DEP_A", 3, "{\"n\":3}", NOW);
        buffer.append("DEP_C", 4, "{\"n\":4}", NOW);

        var replay = buffer.replay(List.of("DEP_A", "DEP_B"), 0, NOW);

        assertThat(replay.events()).extracting(BufferedEvent::sequence).containsExactly(1L, 2L, 3L);
        assertThat(replay.events()).extracting(BufferedEvent::ward).containsExactly("DEP_A", "DEP_B", "DEP_A");
    }

    @Test
    @DisplayName("Resuming with the newest id should replay nothing")
    void nothingAfterTheNewest() {
        buffer.append("DEP_A", 1, "{\"n\":1}", NOW);

        assertThat(buffer.replay(List.of("DEP_A"), 1, NOW).events()).isEmpty();
    }
}
