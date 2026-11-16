package com.hpms.service.encounter.impl;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.EncounterConstants;
import com.hpms.dto.response.encounter.IdentityDueResponse;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.enums.Role;
import com.hpms.service.encounter.EncounterQueueNotifier;
import com.hpms.service.encounter.EncounterQueueStream;
import com.hpms.service.encounter.QueueEventBuffer;
import com.hpms.service.encounter.QueueStreamEvent;
import com.hpms.service.encounter.QueueViewer;
import com.hpms.service.encounter.ReceptionQueues;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Server-Sent Events for the reception queues. The connections themselves live in this process, which is how a
 * stream works; what must survive a restart is not here: the queue is in the database, and the ids and the events a
 * reconnecting screen may ask for are in Redis ({@link QueueEventBuffer}). A screen that loses its connection
 * reconnects, or reads the queue again, and finds everything as it was.
 *
 * <p>With more than one application node a visit registered on one node reaches only the screens connected to that
 * node; fanning the event out between nodes (Redis pub/sub) is the next step when the system runs on several.
 */
@Component
public class SseEncounterQueueBroker implements EncounterQueueStream, EncounterQueueNotifier {

    private static final Logger log = LoggerFactory.getLogger(SseEncounterQueueBroker.class);

    /** A stream that is about to expire still gets a moment, so the client sees a clean end rather than an error. */
    private static final Duration MIN_LIFETIME = Duration.ofSeconds(1);

    private final QueueEventBuffer buffer;
    private final Clock clock;
    private final List<Subscriber> subscribers = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "queue-stream-heartbeat");
        thread.setDaemon(true);
        return thread;
    });

    public SseEncounterQueueBroker(QueueEventBuffer buffer, Clock clock) {
        this.buffer = buffer;
        this.clock = clock;
        long period = EncounterConstants.HEARTBEAT_INTERVAL.toMillis();
        heartbeat.scheduleWithFixedDelay(this::sendHeartbeat, period, period, TimeUnit.MILLISECONDS);
    }

    @PreDestroy
    void stop() {
        heartbeat.shutdownNow();
        subscribers.forEach(subscriber -> subscriber.emitter().complete());
        subscribers.clear();
    }

    // ------------------------------------------------------------------
    // Screens connecting
    // ------------------------------------------------------------------

    @Override
    public SseEmitter subscribe(QueueViewer viewer, Instant tokenExpiresAt, String lastEventId) {
        Set<String> visible = ReceptionQueues.visibleTo(viewer);
        // every token the application issues has an expiry; a missing one is treated as a full access-token lifetime
        Instant expiresAt = tokenExpiresAt != null ? tokenExpiresAt : clock.instant().plus(AuthConstants.ACCESS_TOKEN_TTL);
        Duration lifetime = Duration.between(clock.instant(), expiresAt);
        if (lifetime.compareTo(MIN_LIFETIME) < 0) {
            lifetime = MIN_LIFETIME;
        }

        SseEmitter emitter = createEmitter(lifetime.toMillis());
        Subscriber subscriber = new Subscriber(emitter, visible, viewer.role());
        emitter.onCompletion(() -> subscribers.remove(subscriber));
        emitter.onTimeout(() -> {
            subscribers.remove(subscriber);
            emitter.complete();
        });
        emitter.onError(error -> subscribers.remove(subscriber));
        // Registered before the replay: an event that arrives meanwhile may be sent twice (the screen drops the id it
        // already has) but is never lost.
        subscribers.add(subscriber);

        send(subscriber, SseEmitter.event().comment("connected"));
        replayMissed(subscriber, lastEventId);
        return emitter;
    }

    /** Overridable so that a test can watch what is sent. */
    protected SseEmitter createEmitter(long timeoutMillis) {
        return new SseEmitter(timeoutMillis);
    }

    private void replayMissed(Subscriber subscriber, String lastEventId) {
        Long afterId = parse(lastEventId);
        if (afterId == null) {
            return;
        }
        for (QueueStreamEvent missed : buffer.replay(subscriber.departments(), afterId)) {
            send(subscriber, eventOf(missed));
        }
    }

    private static Long parse(String lastEventId) {
        if (lastEventId == null || lastEventId.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(lastEventId.strip());
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // A patient joined a queue
    // ------------------------------------------------------------------

    @Override
    public void queued(QueueItemResponse event) {
        QueueStreamEvent streamEvent = buffer.append(event);
        for (Subscriber subscriber : subscribers) {
            if (subscriber.departments().contains(event.departmentCode())) {
                send(subscriber, eventOf(streamEvent));
            }
        }
    }

    /**
     * Only receptionists and nurses are reminded, and only those who may read the emergency queue; the reminder is
     * not buffered, so there is no id and nothing to replay.
     */
    @Override
    public void identityDue(IdentityDueResponse reminder) {
        for (Subscriber subscriber : subscribers) {
            boolean mayAct = Role.RECEPTIONIST.is(subscriber.role()) || Role.NURSE.is(subscriber.role());
            if (mayAct && subscriber.departments().contains(EncounterConstants.DEPARTMENT_EMERGENCY)) {
                send(subscriber, SseEmitter.event().name(EncounterConstants.IDENTITY_DUE_STREAM_EVENT_NAME)
                        .data(reminder, MediaType.APPLICATION_JSON));
            }
        }
    }

    private static SseEmitter.SseEventBuilder eventOf(QueueStreamEvent streamEvent) {
        return SseEmitter.event()
                .id(String.valueOf(streamEvent.id()))
                .name(streamEvent.event().codeRed()
                        ? EncounterConstants.CODE_RED_STREAM_EVENT_NAME : EncounterConstants.STREAM_EVENT_NAME)
                .data(streamEvent.event(), MediaType.APPLICATION_JSON);
    }

    void sendHeartbeat() {
        for (Subscriber subscriber : subscribers) {
            send(subscriber, SseEmitter.event().comment("keep-alive"));
        }
    }

    /** One broken connection never affects the others: it is dropped and the rest carry on. */
    private void send(Subscriber subscriber, SseEmitter.SseEventBuilder event) {
        try {
            subscriber.emitter().send(event);
        } catch (IOException | RuntimeException e) {
            subscribers.remove(subscriber);
            try {
                subscriber.emitter().completeWithError(e);
            } catch (RuntimeException ignored) {
                // already finished
            }
            log.debug("Queue stream connection dropped: {}", e.toString());
        }
    }

    private record Subscriber(SseEmitter emitter, Set<String> departments, String role) {
    }
}
