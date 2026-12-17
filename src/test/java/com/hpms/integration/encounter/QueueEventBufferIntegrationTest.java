package com.hpms.integration.encounter;

import com.hpms.dto.response.encounter.EncounterAutoLockedEvent;
import com.hpms.dto.response.encounter.EncounterCalledEvent;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.service.encounter.QueueEventBuffer;
import com.hpms.service.encounter.QueueStreamEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The replay buffer of the real-time queue stream against a real Redis: ids that only grow, replay of what a screen
 * missed in the queues it may read, and a buffer that keeps the newest events only.
 */
class QueueEventBufferIntegrationTest extends AbstractIntegrationTest {

    @Autowired private QueueEventBuffer buffer;

    private static QueueItemResponse event(String encounterId, String department) {
        return new QueueItemResponse(encounterId, "BN-26-0001", "Nguyễn Văn An", 41, "MALE", "Sốt cao", 1, 1,
                LocalDate.of(2026, 11, 16), department, "WAITING", Instant.now());
    }

    @Test
    @DisplayName("Ids only grow, and an event comes back as it was sent")
    void idsGrow() {
        QueueStreamEvent first = buffer.appendQueuedEvent(event("PK-1", "DEP_EMERGENCY"));
        QueueStreamEvent second = buffer.appendQueuedEvent(event("PK-2", "DEP_EMERGENCY"));

        assertThat(second.id()).isGreaterThan(first.id());
        List<QueueStreamEvent> replayed = buffer.findEventsAfter(List.of("DEP_EMERGENCY"), 0);
        assertThat(replayed).extracting(e -> e.event().encounterId()).containsExactly("PK-1", "PK-2");
        assertThat(replayed.get(0).event().patientName()).isEqualTo("Nguyễn Văn An");
    }

    @Test
    @DisplayName("A screen is sent what came after the id it reports, only for the queues it may read")
    void replayAfterAnId() {
        QueueStreamEvent first = buffer.appendQueuedEvent(event("PK-1", "DEP_EMERGENCY"));
        buffer.appendQueuedEvent(event("PK-2", "DEP_OUTPATIENT"));
        buffer.appendQueuedEvent(event("PK-3", "DEP_EMERGENCY"));
        buffer.appendQueuedEvent(event("PK-4", "DEP_OUTPATIENT"));

        assertThat(buffer.findEventsAfter(List.of("DEP_EMERGENCY"), first.id()))
                .extracting(e -> e.event().encounterId()).containsExactly("PK-3");
        assertThat(buffer.findEventsAfter(List.of("DEP_EMERGENCY", "DEP_OUTPATIENT"), first.id()))
                .extracting(e -> e.event().encounterId()).containsExactly("PK-2", "PK-3", "PK-4");
        assertThat(buffer.findEventsAfter(List.of("DEP_INPATIENT"), 0)).isEmpty();
    }

    @Test
    @DisplayName("The buffer keeps the newest 500 events of a queue and forgets the older ones")
    void keepsTheNewestEventsOnly() {
        for (int i = 1; i <= 505; i++) {
            buffer.appendQueuedEvent(event("PK-" + i, "DEP_OUTPATIENT"));
        }

        List<QueueStreamEvent> kept = buffer.findEventsAfter(List.of("DEP_OUTPATIENT"), 0);

        assertThat(kept).hasSize(500);
        assertThat(kept.get(0).event().encounterId()).isEqualTo("PK-6");
        assertThat(kept.get(kept.size() - 1).event().encounterId()).isEqualTo("PK-505");
    }

    @Test
    @DisplayName("A call is kept with the events of its department and replayed after the id, named as a call")
    void callsAreKeptAndReplayed() {
        QueueStreamEvent queued = buffer.appendQueuedEvent(event("PK-1", "DEP_OUTPATIENT"));
        QueueStreamEvent called = buffer.appendCalledEvent(new EncounterCalledEvent("PK-1", "DEP_OUTPATIENT", 4,
                "Phan Huỳnh Hùng", java.time.Instant.now()));
        buffer.appendCalledEvent(new EncounterCalledEvent("PK-2", "DEP_EMERGENCY", 1, "Bác sĩ khác",
                java.time.Instant.now()));

        List<QueueStreamEvent> replayed = buffer.findEventsAfter(List.of("DEP_OUTPATIENT"), queued.id());

        assertThat(called.id()).isGreaterThan(queued.id());
        assertThat(replayed).hasSize(1);
        assertThat(replayed.get(0).id()).isEqualTo(called.id());
        assertThat(replayed.get(0).sseName()).isEqualTo("ENCOUNTER_CALL");
        assertThat(replayed.get(0).called().queueNumber()).isEqualTo(4);
        assertThat(replayed.get(0).called().doctorName()).isEqualTo("Phan Huỳnh Hùng");
    }

    @Test
    @DisplayName("An auto-lock is kept with the events of its department and replayed under its own name")
    void autoLocksAreKeptAndReplayed() {
        EncounterAutoLockedEvent locked = new EncounterAutoLockedEvent("PK-1", "DEP_OUTPATIENT", 4, "WAITING",
                Instant.parse("2026-12-16T03:00:00Z"));
        QueueStreamEvent kept = buffer.appendAutoLockedEvent(locked);

        List<QueueStreamEvent> replayed = buffer.findEventsAfter(List.of("DEP_OUTPATIENT"), kept.id() - 1);

        assertThat(replayed).singleElement().satisfies(event -> {
            assertThat(event.sseName()).isEqualTo("ENCOUNTER_AUTO_LOCKED");
            assertThat(event.autoLocked()).isEqualTo(locked);
        });
    }
}
