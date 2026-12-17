package com.hpms.service.encounter.impl;

import com.hpms.dto.response.encounter.EncounterAutoLockedEvent;
import com.hpms.dto.response.encounter.EncounterCalledEvent;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.exception.AppException;
import com.hpms.service.encounter.QueueEventBuffer;
import com.hpms.service.encounter.QueueStreamEvent;
import com.hpms.service.encounter.Caller;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SseEncounterQueueBrokerTest {

    private static final Instant NOW = Instant.parse("2026-11-16T02:00:00Z");
    private static final String SESSION_ID = "ses_screen";

    private FakeBuffer buffer;
    private List<RecordingEmitter> emitters;
    private List<Long> timeouts;
    private SseEncounterQueueBroker broker;

    @BeforeEach
    void setUp() {
        buffer = new FakeBuffer();
        emitters = new ArrayList<>();
        timeouts = new ArrayList<>();
        broker = new SseEncounterQueueBroker(buffer, Clock.fixed(NOW, ZoneOffset.UTC)) {
            @Override
            protected SseEmitter createEmitter(long timeoutMillis) {
                timeouts.add(timeoutMillis);
                RecordingEmitter emitter = new RecordingEmitter(timeoutMillis);
                emitters.add(emitter);
                return emitter;
            }
        };
    }

    @AfterEach
    void tearDown() {
        broker.closeAllStreams();
    }

    private static Caller receptionist() {
        return new Caller("usr_r", "RECEPTIONIST", Set.of());
    }

    private static Caller nurseOf(String department) {
        return new Caller("usr_n", "NURSE", Set.of(department));
    }

    private static QueueItemResponse event(String encounterId, String department) {
        return new QueueItemResponse(encounterId, "BN-26-0001", "Nguyễn Văn An", 41, "MALE", "Sốt cao", 1, 4,
                LocalDate.of(2026, 11, 16), department, "WAITING", NOW);
    }

    private static EncounterCalledEvent called(String encounterId, String department, int queueNumber) {
        return new EncounterCalledEvent(encounterId, department, queueNumber, "Phan Huỳnh Hùng", NOW);
    }

    private Instant in(long seconds) {
        return NOW.plusSeconds(seconds);
    }

    // ---------------- who receives what ----------------

    @Test
    @DisplayName("A screen is greeted when it connects, and a receptionist gets the events of both queues")
    void receptionistReceivesBothQueues() {
        broker.openQueueStream(receptionist(), SESSION_ID, in(900), null);

        broker.notifyEncounterQueued(event("PK-1", "DEP_EMERGENCY"));
        broker.notifyEncounterQueued(event("PK-2", "DEP_OUTPATIENT"));

        List<String> frames = emitters.get(0).frames();
        assertThat(frames.get(0)).contains("connected");
        assertThat(frames).anyMatch(frame -> frame.contains("PK-1") && frame.contains("ENCOUNTER_QUEUED"));
        assertThat(frames).anyMatch(frame -> frame.contains("PK-2"));
    }

    @Test
    @DisplayName("A nurse only receives the events of the queue of her department")
    void nurseReceivesOnlyHerQueue() {
        broker.openQueueStream(nurseOf("DEP_EMERGENCY"), SESSION_ID, in(900), null);

        broker.notifyEncounterQueued(event("PK-1", "DEP_EMERGENCY"));
        broker.notifyEncounterQueued(event("PK-2", "DEP_OUTPATIENT"));

        List<String> frames = emitters.get(0).frames();
        assertThat(frames).anyMatch(frame -> frame.contains("PK-1"));
        assertThat(frames).noneMatch(frame -> frame.contains("PK-2"));
    }

    @Test
    @DisplayName("Every event carries the id the buffer gave it, which a screen reports back as Last-Event-ID")
    void eventsCarryTheirId() {
        broker.openQueueStream(receptionist(), SESSION_ID, in(900), null);

        broker.notifyEncounterQueued(event("PK-1", "DEP_EMERGENCY"));
        broker.notifyEncounterQueued(event("PK-2", "DEP_EMERGENCY"));

        assertThat(emitters.get(0).frames()).anyMatch(frame -> frame.contains("id:1") && frame.contains("PK-1"));
        assertThat(emitters.get(0).frames()).anyMatch(frame -> frame.contains("id:2") && frame.contains("PK-2"));
    }

    @Test
    @DisplayName("The message holds no citizen ID, phone number or address")
    void messageHoldsNoPii() {
        assertThat(QueueItemResponse.class.getRecordComponents()).extracting(c -> c.getName())
                .doesNotContain("citizenId", "phoneNumber", "address", "patientDateOfBirth");
    }

    // ---------------- reconnecting ----------------

    @Test
    @DisplayName("A screen that reconnects with Last-Event-ID is sent what it missed in its queues, oldest first")
    void replaysWhatWasMissed() {
        buffer.appendQueuedEvent(event("PK-1", "DEP_EMERGENCY"));
        buffer.appendQueuedEvent(event("PK-2", "DEP_OUTPATIENT"));
        buffer.appendQueuedEvent(event("PK-3", "DEP_EMERGENCY"));
        buffer.appendQueuedEvent(event("PK-4", "DEP_EMERGENCY"));

        broker.openQueueStream(nurseOf("DEP_EMERGENCY"), SESSION_ID, in(900), "1");

        List<String> frames = emitters.get(0).frames();
        assertThat(frames).anyMatch(frame -> frame.contains("PK-3"));
        assertThat(frames).anyMatch(frame -> frame.contains("PK-4"));
        assertThat(frames).noneMatch(frame -> frame.contains("PK-1"));   // before the id the screen reported
        assertThat(frames).noneMatch(frame -> frame.contains("PK-2"));   // another department
        assertThat(frames.indexOf(frames.stream().filter(f -> f.contains("PK-3")).findFirst().orElseThrow()))
                .isLessThan(frames.indexOf(frames.stream().filter(f -> f.contains("PK-4")).findFirst().orElseThrow()));
    }

    @Test
    @DisplayName("A first connection, or an id that is not a number, replays nothing")
    void noReplayWithoutAUsableId() {
        buffer.appendQueuedEvent(event("PK-1", "DEP_EMERGENCY"));

        broker.openQueueStream(receptionist(), SESSION_ID, in(900), null);
        broker.openQueueStream(receptionist(), SESSION_ID, in(900), "abc");
        broker.openQueueStream(receptionist(), SESSION_ID, in(900), "  ");

        for (RecordingEmitter emitter : emitters) {
            assertThat(emitter.frames()).noneMatch(frame -> frame.contains("PK-1"));
        }
    }

    // ---------------- failures ----------------

    @Test
    @DisplayName("One broken connection is dropped and the others keep receiving")
    void aBrokenConnectionDoesNotAffectTheOthers() {
        broker.openQueueStream(receptionist(), SESSION_ID, in(900), null);
        broker.openQueueStream(receptionist(), SESSION_ID, in(900), null);
        emitters.get(0).failOnSend();

        broker.notifyEncounterQueued(event("PK-1", "DEP_EMERGENCY"));
        broker.notifyEncounterQueued(event("PK-2", "DEP_EMERGENCY"));

        assertThat(emitters.get(1).frames()).anyMatch(frame -> frame.contains("PK-1"));
        assertThat(emitters.get(1).frames()).anyMatch(frame -> frame.contains("PK-2"));
        // the broken one was removed after its first failure and not asked again
        assertThat(emitters.get(0).sendAttemptsAfterFailure()).isEqualTo(1);
    }

    @Test
    @DisplayName("If no id can be assigned the failure reaches the caller, who reports it to the receptionist")
    void aFailureToAssignAnIdIsReported() {
        broker.openQueueStream(receptionist(), SESSION_ID, in(900), null);
        buffer.failToAppend();

        assertThatThrownBy(() -> broker.notifyEncounterQueued(event("PK-1", "DEP_EMERGENCY")))
                .isInstanceOf(IllegalStateException.class);
    }

    // ---------------- connection lifetime ----------------

    @Test
    @DisplayName("The stream lasts until the token expires, and never less than a second")
    void lifetimeFollowsTheToken() {
        broker.openQueueStream(receptionist(), SESSION_ID, in(600), null);
        broker.openQueueStream(receptionist(), SESSION_ID, in(0), null);
        broker.openQueueStream(receptionist(), SESSION_ID, in(-30), null);

        assertThat(timeouts).containsExactly(600_000L, 1_000L, 1_000L);
    }

    @Test
    @DisplayName("A token without an expiry is given the lifetime of an access token")
    void lifetimeWithoutAnExpiry() {
        broker.openQueueStream(receptionist(), SESSION_ID, null, null);

        assertThat(timeouts).containsExactly(15 * 60 * 1000L);
    }

    @Test
    @DisplayName("A role that may not read a queue cannot open a stream")
    void otherRolesAreRefused() {
        for (String role : List.of("ADMIN", "PATIENT", "PARACLINICAL_TECHNICIAN")) {
            assertThatThrownBy(() -> broker.openQueueStream(new Caller("usr_x", role, Set.of("DEP_EMERGENCY")), SESSION_ID, in(900),
                    null))
                    .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("ENC_005"));
        }
        assertThat(emitters).isEmpty();
    }

    @Test
    @DisplayName("A heartbeat keeps every connection open")
    void heartbeat() {
        broker.openQueueStream(receptionist(), SESSION_ID, in(900), null);
        broker.openQueueStream(nurseOf("DEP_EMERGENCY"), SESSION_ID, in(900), null);

        broker.sendHeartbeat();

        for (RecordingEmitter emitter : emitters) {
            assertThat(emitter.frames()).anyMatch(frame -> frame.contains("keep-alive"));
        }
    }

    // ---------------- a doctor calls a patient in ----------------

    @Test
    @DisplayName("A call is sent as ENCOUNTER_CALL with the queue number and the doctor, and with no name of the patient")
    void callIsSentWithoutThePatientsName() {
        broker.openQueueStream(nurseOf("DEP_OUTPATIENT"), SESSION_ID, in(900), null);

        broker.notifyEncounterCalled(called("PK-1", "DEP_OUTPATIENT", 3));

        String frame = emitters.get(0).frames().stream().filter(f -> f.contains("ENCOUNTER_CALL")).findFirst()
                .orElseThrow();
        assertThat(frame).contains("PK-1", "DEP_OUTPATIENT", "queueNumber=3", "Phan Huỳnh Hùng");
        assertThat(frame).doesNotContain("patientName", "Nguyễn Văn An", "BN-26-0001");
    }

    @Test
    @DisplayName("A call reaches the screens of its department only, and a receptionist gets the calls of both queues")
    void callGoesToItsDepartmentOnly() {
        broker.openQueueStream(nurseOf("DEP_EMERGENCY"), SESSION_ID, in(900), null);
        broker.openQueueStream(nurseOf("DEP_OUTPATIENT"), SESSION_ID, in(900), null);
        broker.openQueueStream(receptionist(), SESSION_ID, in(900), null);

        broker.notifyEncounterCalled(called("PK-1", "DEP_OUTPATIENT", 3));

        assertThat(emitters.get(0).frames()).noneMatch(frame -> frame.contains("ENCOUNTER_CALL"));
        assertThat(emitters.get(1).frames()).anyMatch(frame -> frame.contains("ENCOUNTER_CALL"));
        assertThat(emitters.get(2).frames()).anyMatch(frame -> frame.contains("ENCOUNTER_CALL"));
    }

    @Test
    @DisplayName("A call and a patient joining a queue are told apart by the name of the event, and share one numbering")
    void callAndQueuedShareTheNumbering() {
        broker.openQueueStream(receptionist(), SESSION_ID, in(900), null);

        broker.notifyEncounterQueued(event("PK-1", "DEP_OUTPATIENT"));
        broker.notifyEncounterCalled(called("PK-1", "DEP_OUTPATIENT", 4));

        List<String> frames = emitters.get(0).frames();
        assertThat(frames).anyMatch(frame -> frame.contains("id:1") && frame.contains("ENCOUNTER_QUEUED"));
        assertThat(frames).anyMatch(frame -> frame.contains("id:2") && frame.contains("ENCOUNTER_CALL"));
    }

    @Test
    @DisplayName("A screen that reconnects is sent the calls it missed, still named ENCOUNTER_CALL")
    void missedCallsAreReplayed() {
        buffer.appendQueuedEvent(event("PK-1", "DEP_OUTPATIENT"));
        buffer.appendCalledEvent(called("PK-1", "DEP_OUTPATIENT", 4));
        buffer.appendCalledEvent(called("PK-2", "DEP_EMERGENCY", 1));

        broker.openQueueStream(nurseOf("DEP_OUTPATIENT"), SESSION_ID, in(900), "1");

        List<String> frames = emitters.get(0).frames();
        assertThat(frames).anyMatch(frame -> frame.contains("id:2") && frame.contains("ENCOUNTER_CALL"));
        assertThat(frames).noneMatch(frame -> frame.contains("PK-2"));
    }

    @Test
    @DisplayName("When no id can be given to a call, the failure reaches the caller of the notifier")
    void callFailsWhenNoIdCanBeGiven() {
        broker.openQueueStream(receptionist(), SESSION_ID, in(900), null);
        buffer.failToAppend();

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> broker.notifyEncounterCalled(called("PK-1", "DEP_OUTPATIENT", 3)))
                .isInstanceOf(IllegalStateException.class);
    }

    // ---------------- the system locks a visit ----------------

    @Test
    @DisplayName("An auto-lock reaches the screens of its department only, and is replayed to one that missed it")
    void autoLockGoesToItsDepartment() {
        broker.openQueueStream(nurseOf("DEP_EMERGENCY"), SESSION_ID, in(900), null);
        broker.openQueueStream(nurseOf("DEP_OUTPATIENT"), SESSION_ID, in(900), null);

        broker.notifyEncounterAutoLocked(new EncounterAutoLockedEvent("PK-1", "DEP_OUTPATIENT", 3, "WAITING", NOW));
        broker.openQueueStream(nurseOf("DEP_OUTPATIENT"), SESSION_ID, in(900), "0");

        assertThat(emitters.get(0).frames()).noneMatch(frame -> frame.contains("ENCOUNTER_AUTO_LOCKED"));
        for (RecordingEmitter emitter : emitters.subList(1, 3)) {
            assertThat(emitter.frames())
                    .anyMatch(frame -> frame.contains("ENCOUNTER_AUTO_LOCKED") && frame.contains("PK-1"));
        }
    }

    @Test
    @DisplayName("Closing a session ends only its streams; the other screens keep receiving events")
    void closingASessionEndsOnlyItsStreams() {
        broker.openQueueStream(receptionist(), SESSION_ID, in(900), null);
        broker.openQueueStream(receptionist(), "ses_other", in(900), null);

        broker.closeSessionStreams(SESSION_ID);
        broker.notifyEncounterQueued(event("PK-1", "DEP_OUTPATIENT"));

        assertThat(emitters.get(0).frames()).noneMatch(frame -> frame.contains("PK-1"));
        assertThat(emitters.get(1).frames()).anyMatch(frame -> frame.contains("PK-1"));
    }

    // ---------------- test doubles ----------------

    /** An emitter that records what is sent to it and can be told to fail like a connection the client closed. */
    private static final class RecordingEmitter extends SseEmitter {

        private final List<String> frames = new ArrayList<>();
        private boolean failing;
        private int attemptsAfterFailure;

        RecordingEmitter(long timeout) {
            super(timeout);
        }

        void failOnSend() {
            failing = true;
        }

        List<String> frames() {
            return frames;
        }

        int sendAttemptsAfterFailure() {
            return attemptsAfterFailure;
        }

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            if (failing) {
                attemptsAfterFailure++;
                throw new IOException("client closed the connection");
            }
            frames.add(builder.build().stream().map(ResponseBodyEmitter.DataWithMediaType::getData)
                    .map(String::valueOf).collect(Collectors.joining()));
        }
    }

    /** A buffer that numbers events 1, 2, 3, ... like the sequence in Redis. */
    private static final class FakeBuffer implements QueueEventBuffer {

        private final List<QueueStreamEvent> kept = new ArrayList<>();
        private long next = 1;
        private boolean failing;

        void failToAppend() {
            failing = true;
        }

        @Override
        public QueueStreamEvent appendQueuedEvent(QueueItemResponse event) {
            if (failing) {
                throw new IllegalStateException("no id");
            }
            QueueStreamEvent streamEvent = new QueueStreamEvent(next++, NOW, event);
            kept.add(streamEvent);
            return streamEvent;
        }

        @Override
        public QueueStreamEvent appendCalledEvent(EncounterCalledEvent event) {
            if (failing) {
                throw new IllegalStateException("no id");
            }
            QueueStreamEvent streamEvent = new QueueStreamEvent(next++, NOW, event);
            kept.add(streamEvent);
            return streamEvent;
        }

        @Override
        public QueueStreamEvent appendAutoLockedEvent(EncounterAutoLockedEvent event) {
            QueueStreamEvent streamEvent = new QueueStreamEvent(next++, NOW, event);
            kept.add(streamEvent);
            return streamEvent;
        }

        @Override
        public List<QueueStreamEvent> findEventsAfter(Collection<String> departmentCodes, long afterId) {
            return kept.stream()
                    .filter(e -> e.id() > afterId && departmentCodes.contains(e.departmentCode()))
                    .toList();
        }
    }
}
