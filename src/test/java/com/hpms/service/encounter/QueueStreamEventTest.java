package com.hpms.service.encounter;

import com.hpms.dto.response.encounter.EncounterAutoLockedEvent;
import com.hpms.dto.response.encounter.EncounterCalledEvent;
import com.hpms.dto.response.encounter.QueueItemResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The events are kept in Redis as JSON for a few minutes, so an event written before a call existed must still be read
 * after the application is updated.
 */
class QueueStreamEventTest {

    private static final Instant AT = Instant.parse("2026-11-25T02:15:42Z");
    private final JsonMapper mapper = JsonMapper.builder().build();

    private static QueueItemResponse queued() {
        return new QueueItemResponse("PK-1", "BN-26-0001", "Nguyễn Văn An", 41, "MALE", "Sốt cao", 2, 3,
                LocalDate.of(2026, 11, 25), "DEP_OUTPATIENT", "WAITING", AT);
    }

    private static EncounterCalledEvent called() {
        return new EncounterCalledEvent("PK-1", "DEP_OUTPATIENT", 3, "Phan Huỳnh Hùng", AT);
    }

    @Test
    @DisplayName("A patient who joined a queue is a queued event, named ENCOUNTER_QUEUED, with the queue item as data")
    void queuedEvent() {
        QueueStreamEvent event = new QueueStreamEvent(7, AT, queued());

        assertThat(event.sseName()).isEqualTo("ENCOUNTER_QUEUED");
        assertThat(event.payload()).isEqualTo(queued());
        assertThat(event.departmentCode()).isEqualTo("DEP_OUTPATIENT");
    }

    @Test
    @DisplayName("A patient called in is a called event, named ENCOUNTER_CALL, with the call as data")
    void calledEvent() {
        QueueStreamEvent event = new QueueStreamEvent(8, AT, called());

        assertThat(event.sseName()).isEqualTo("ENCOUNTER_CALL");
        assertThat(event.payload()).isEqualTo(called());
        assertThat(event.departmentCode()).isEqualTo("DEP_OUTPATIENT");
    }

    @Test
    @DisplayName("A visit the system locked is named ENCOUNTER_AUTO_LOCKED and survives being kept as JSON")
    void autoLockedEvent() {
        EncounterAutoLockedEvent locked = new EncounterAutoLockedEvent("PK-1", "DEP_OUTPATIENT", 3, "WAITING", AT);
        QueueStreamEvent event = new QueueStreamEvent(9, AT, locked);

        assertThat(event.sseName()).isEqualTo("ENCOUNTER_AUTO_LOCKED");
        assertThat(event.payload()).isEqualTo(locked);
        assertThat(event.departmentCode()).isEqualTo("DEP_OUTPATIENT");
        assertThat(mapper.readValue(mapper.writeValueAsString(event), QueueStreamEvent.class)).isEqualTo(event);
    }

    @Test
    @DisplayName("Both kinds survive being written as JSON and read back")
    void jsonRoundTrip() {
        QueueStreamEvent queued = new QueueStreamEvent(7, AT, queued());
        QueueStreamEvent called = new QueueStreamEvent(8, AT, called());

        assertThat(mapper.readValue(mapper.writeValueAsString(queued), QueueStreamEvent.class)).isEqualTo(queued);
        QueueStreamEvent readBack = mapper.readValue(mapper.writeValueAsString(called), QueueStreamEvent.class);
        assertThat(readBack).isEqualTo(called);
        assertThat(readBack.sseName()).isEqualTo("ENCOUNTER_CALL");
    }

    @Test
    @DisplayName("An event kept before calls existed, which has no called part, is read as a queued event")
    void eventKeptByAnOlderVersion() {
        String older = "{\"id\":5,\"at\":\"2026-11-25T02:15:42Z\",\"event\":" + mapper.writeValueAsString(queued()) + "}";

        QueueStreamEvent event = mapper.readValue(older, QueueStreamEvent.class);

        assertThat(event.called()).isNull();
        assertThat(event.sseName()).isEqualTo("ENCOUNTER_QUEUED");
        assertThat(event.event()).isEqualTo(queued());
    }

    @Test
    @DisplayName("The JSON of an event holds the parts of the record only, not the helper methods")
    void jsonHoldsNothingElse() {
        String json = mapper.writeValueAsString(new QueueStreamEvent(8, AT, called()));

        assertThat(json).contains("\"id\"", "\"at\"", "\"event\"", "\"called\"");
        assertThat(json).doesNotContain("sseName", "payload", "departmentCode\":\"DEP_OUTPATIENT\",\"departmentCode");
    }
}
