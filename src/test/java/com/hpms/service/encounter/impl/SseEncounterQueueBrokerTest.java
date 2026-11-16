package com.hpms.service.encounter.impl;

import com.hpms.dto.response.encounter.IdentityDueResponse;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.exception.AppException;
import com.hpms.service.encounter.QueueEventBuffer;
import com.hpms.service.encounter.QueueStreamEvent;
import com.hpms.service.encounter.QueueViewer;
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
        broker.stop();
    }

    private static QueueViewer receptionist() {
        return new QueueViewer("usr_r", "RECEPTIONIST", Set.of());
    }

    private static QueueViewer nurseOf(String department) {
        return new QueueViewer("usr_n", "NURSE", Set.of(department));
    }

    private static QueueItemResponse event(String encounterId, String department) {
        return new QueueItemResponse(encounterId, "BN-26-0001", "Nguyễn Văn An", 41, "MALE", "Sốt cao", 1, 4,
                LocalDate.of(2026, 11, 16), department, "WAITING", NOW, false);
    }

    private Instant in(long seconds) {
        return NOW.plusSeconds(seconds);
    }

    // ---------------- who receives what ----------------

    @Test
    @DisplayName("A screen is greeted when it connects, and a receptionist gets the events of both queues")
    void receptionistReceivesBothQueues() {
        broker.subscribe(receptionist(), in(900), null);

        broker.queued(event("PK-1", "DEP_EMERGENCY"));
        broker.queued(event("PK-2", "DEP_OUTPATIENT"));

        List<String> frames = emitters.get(0).frames();
        assertThat(frames.get(0)).contains("connected");
        assertThat(frames).anyMatch(frame -> frame.contains("PK-1") && frame.contains("ENCOUNTER_QUEUED"));
        assertThat(frames).anyMatch(frame -> frame.contains("PK-2"));
    }

    @Test
    @DisplayName("A nurse only receives the events of the queue of her department")
    void nurseReceivesOnlyHerQueue() {
        broker.subscribe(nurseOf("DEP_EMERGENCY"), in(900), null);

        broker.queued(event("PK-1", "DEP_EMERGENCY"));
        broker.queued(event("PK-2", "DEP_OUTPATIENT"));

        List<String> frames = emitters.get(0).frames();
        assertThat(frames).anyMatch(frame -> frame.contains("PK-1"));
        assertThat(frames).noneMatch(frame -> frame.contains("PK-2"));
    }

    @Test
    @DisplayName("Every event carries the id the buffer gave it, which a screen reports back as Last-Event-ID")
    void eventsCarryTheirId() {
        broker.subscribe(receptionist(), in(900), null);

        broker.queued(event("PK-1", "DEP_EMERGENCY"));
        broker.queued(event("PK-2", "DEP_EMERGENCY"));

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
        buffer.append(event("PK-1", "DEP_EMERGENCY"));
        buffer.append(event("PK-2", "DEP_OUTPATIENT"));
        buffer.append(event("PK-3", "DEP_EMERGENCY"));
        buffer.append(event("PK-4", "DEP_EMERGENCY"));

        broker.subscribe(nurseOf("DEP_EMERGENCY"), in(900), "1");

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
        buffer.append(event("PK-1", "DEP_EMERGENCY"));

        broker.subscribe(receptionist(), in(900), null);
        broker.subscribe(receptionist(), in(900), "abc");
        broker.subscribe(receptionist(), in(900), "  ");

        for (RecordingEmitter emitter : emitters) {
            assertThat(emitter.frames()).noneMatch(frame -> frame.contains("PK-1"));
        }
    }

    // ---------------- failures ----------------

    @Test
    @DisplayName("One broken connection is dropped and the others keep receiving")
    void aBrokenConnectionDoesNotAffectTheOthers() {
        broker.subscribe(receptionist(), in(900), null);
        broker.subscribe(receptionist(), in(900), null);
        emitters.get(0).failOnSend();

        broker.queued(event("PK-1", "DEP_EMERGENCY"));
        broker.queued(event("PK-2", "DEP_EMERGENCY"));

        assertThat(emitters.get(1).frames()).anyMatch(frame -> frame.contains("PK-1"));
        assertThat(emitters.get(1).frames()).anyMatch(frame -> frame.contains("PK-2"));
        // the broken one was removed after its first failure and not asked again
        assertThat(emitters.get(0).sendAttemptsAfterFailure()).isEqualTo(1);
    }

    @Test
    @DisplayName("If no id can be assigned the failure reaches the caller, who reports it to the receptionist")
    void aFailureToAssignAnIdIsReported() {
        broker.subscribe(receptionist(), in(900), null);
        buffer.failToAppend();

        assertThatThrownBy(() -> broker.queued(event("PK-1", "DEP_EMERGENCY")))
                .isInstanceOf(IllegalStateException.class);
    }

    // ---------------- connection lifetime ----------------

    @Test
    @DisplayName("The stream lasts until the token expires, and never less than a second")
    void lifetimeFollowsTheToken() {
        broker.subscribe(receptionist(), in(600), null);
        broker.subscribe(receptionist(), in(0), null);
        broker.subscribe(receptionist(), in(-30), null);

        assertThat(timeouts).containsExactly(600_000L, 1_000L, 1_000L);
    }

    @Test
    @DisplayName("A token without an expiry is given the lifetime of an access token")
    void lifetimeWithoutAnExpiry() {
        broker.subscribe(receptionist(), null, null);

        assertThat(timeouts).containsExactly(15 * 60 * 1000L);
    }

    @Test
    @DisplayName("A role that may not read a queue cannot open a stream")
    void otherRolesAreRefused() {
        for (String role : List.of("ADMIN", "PATIENT", "PARACLINICAL_TECHNICIAN")) {
            assertThatThrownBy(() -> broker.subscribe(new QueueViewer("usr_x", role, Set.of("DEP_EMERGENCY")), in(900),
                    null))
                    .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("ENC_005"));
        }
        assertThat(emitters).isEmpty();
    }

    @Test
    @DisplayName("A heartbeat keeps every connection open")
    void heartbeat() {
        broker.subscribe(receptionist(), in(900), null);
        broker.subscribe(nurseOf("DEP_EMERGENCY"), in(900), null);

        broker.sendHeartbeat();

        for (RecordingEmitter emitter : emitters) {
            assertThat(emitter.frames()).anyMatch(frame -> frame.contains("keep-alive"));
        }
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
        public QueueStreamEvent append(QueueItemResponse event) {
            if (failing) {
                throw new IllegalStateException("no id");
            }
            QueueStreamEvent streamEvent = new QueueStreamEvent(next++, NOW, event);
            kept.add(streamEvent);
            return streamEvent;
        }

        @Override
        public List<QueueStreamEvent> replay(Collection<String> departments, long afterId) {
            return kept.stream()
                    .filter(e -> e.id() > afterId && departments.contains(e.event().departmentCode()))
                    .toList();
        }
    }

    // ---------------- code red ----------------

    private static QueueItemResponse codeRedEvent(String encounterId) {
        return new QueueItemResponse(encounterId, "BN-26-0450", "CODE RED - 0450", null, null, "Ngưng tim", 1, 4,
                LocalDate.of(2026, 11, 16), "DEP_EMERGENCY", "WAITING", NOW, true);
    }

    @Test
    @DisplayName("A Code Red visit is sent as its own event, so a screen can raise an alarm; others keep their name")
    void codeRedIsItsOwnEvent() {
        broker.subscribe(receptionist(), in(900), null);

        broker.queued(codeRedEvent("PK-9"));
        broker.queued(event("PK-1", "DEP_EMERGENCY"));

        List<String> frames = emitters.get(0).frames();
        assertThat(frames).anyMatch(frame -> frame.contains("PK-9") && frame.contains("CODE_RED"));
        assertThat(frames).anyMatch(frame -> frame.contains("PK-1") && frame.contains("ENCOUNTER_QUEUED"));
        assertThat(frames).noneMatch(frame -> frame.contains("PK-1") && frame.contains("CODE_RED"));
    }

    @Test
    @DisplayName("A Code Red visit that a screen missed is replayed under the same event name")
    void codeRedIsReplayedAsCodeRed() {
        buffer.append(codeRedEvent("PK-9"));

        broker.subscribe(nurseOf("DEP_EMERGENCY"), in(900), "0");

        assertThat(emitters.get(0).frames()).anyMatch(frame -> frame.contains("PK-9") && frame.contains("CODE_RED"));
    }

    // ---------------- identity reminder ----------------

    private static IdentityDueResponse due(String encounterId) {
        return new IdentityDueResponse(encounterId, "BN-26-0450", "CODE RED - 26-0450", NOW.plusSeconds(1800), 30);
    }

    @Test
    @DisplayName("A receptionist and a nurse of the emergency department are reminded; a nurse of another department, a doctor are not")
    void theReminderReachesOnlyThoseWhoCanAct() {
        broker.subscribe(receptionist(), in(900), null);
        broker.subscribe(nurseOf("DEP_EMERGENCY"), in(900), null);
        broker.subscribe(nurseOf("DEP_OUTPATIENT"), in(900), null);
        broker.subscribe(new QueueViewer("usr_d", "DOCTOR", Set.of("DEP_EMERGENCY")), in(900), null);

        broker.identityDue(due("PK-5"));

        assertThat(emitters.get(0).frames()).anyMatch(frame -> frame.contains("PK-5")
                && frame.contains("CODE_RED_IDENTITY_DUE"));
        assertThat(emitters.get(1).frames()).anyMatch(frame -> frame.contains("PK-5"));
        assertThat(emitters.get(2).frames()).noneMatch(frame -> frame.contains("PK-5"));
        assertThat(emitters.get(3).frames()).noneMatch(frame -> frame.contains("PK-5"));
    }

    @Test
    @DisplayName("The reminder is not kept for replay and carries no id, so a screen that connects later does not get it")
    void theReminderIsNotReplayed() {
        broker.subscribe(receptionist(), in(900), null);
        broker.identityDue(due("PK-5"));

        assertThat(emitters.get(0).frames()).noneMatch(frame -> frame.contains("PK-5") && frame.contains("id:"));
        assertThat(buffer.replay(List.of("DEP_EMERGENCY"), 0)).isEmpty();
    }
}
