package com.hpms.service.encounter.impl;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.EncounterConstants;
import com.hpms.dto.response.encounter.EncounterAutoLockedEvent;
import com.hpms.dto.response.encounter.EncounterCalledEvent;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.service.encounter.EncounterQueueNotifier;
import com.hpms.service.encounter.EncounterQueueStream;
import com.hpms.service.encounter.QueueEventBuffer;
import com.hpms.service.encounter.QueueStreamEvent;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.ReceptionQueues;
import com.hpms.service.security.token.TokenRevocationStore;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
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
    private final TokenRevocationStore revocationStore;
    private final Clock clock;
    private final List<Subscriber> subscribers = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "queue-stream-heartbeat");
        thread.setDaemon(true);
        return thread;
    });

    @Autowired
    public SseEncounterQueueBroker(QueueEventBuffer buffer, TokenRevocationStore revocationStore, Clock clock) {
        this.buffer = buffer;
        this.revocationStore = revocationStore;
        this.clock = clock;
        long period = EncounterConstants.HEARTBEAT_INTERVAL.toMillis();
        heartbeat.scheduleWithFixedDelay(this::sendHeartbeat, period, period, TimeUnit.MILLISECONDS);
    }

    /** Test-friendly constructor without a revocation store. */
    public SseEncounterQueueBroker(QueueEventBuffer buffer, Clock clock) {
        this(buffer, null, clock);
    }

    @PreDestroy
    void closeAllStreams() {
        heartbeat.shutdownNow();
        subscribers.forEach(subscriber -> subscriber.emitter().complete());
        subscribers.clear();
    }

    // ------------------------------------------------------------------
    // Screens connecting
    // ------------------------------------------------------------------

    @Override
    public SseEmitter openQueueStream(Caller caller, String sessionId, Instant tokenExpiresAt, String lastEventId) {
        Set<String> readableDepartmentCodes = ReceptionQueues.departmentCodesReadableBy(caller);
        // every token the application issues has an expiry; a missing one is treated as a full access-token lifetime
        Instant expiresAt = tokenExpiresAt != null ? tokenExpiresAt : clock.instant().plus(AuthConstants.ACCESS_TOKEN_TTL);
        Duration lifetime = Duration.between(clock.instant(), expiresAt);
        if (lifetime.compareTo(MIN_LIFETIME) < 0) {
            lifetime = MIN_LIFETIME;
        }

        SseEmitter emitter = createEmitter(lifetime.toMillis());
        Subscriber subscriber = new Subscriber(emitter, sessionId, expiresAt, readableDepartmentCodes);
        emitter.onCompletion(() -> subscribers.remove(subscriber));
        emitter.onTimeout(() -> {
            subscribers.remove(subscriber);
            emitter.complete();
        });
        emitter.onError(error -> subscribers.remove(subscriber));
        // Registered before the replay: an event that arrives meanwhile may be sent twice (the screen drops the id it
        // already has) but is never lost.
        subscribers.add(subscriber);

        sendOrDropSubscriber(subscriber, SseEmitter.event().comment("connected"));
        replayMissed(subscriber, lastEventId);
        return emitter;
    }

    /** Ends the streams of a session, for example when its workstation is locked. */
    @Override
    public void closeSessionStreams(String sessionId) {
        for (Subscriber subscriber : subscribers) {
            if (sessionId != null && Objects.equals(sessionId, subscriber.sessionId())) {
                subscribers.remove(subscriber);
                try {
                    subscriber.emitter().complete();
                } catch (RuntimeException ignored) {
                    // already finished
                }
            }
        }
    }

    /** Overridable so that a test can watch what is sent. */
    protected SseEmitter createEmitter(long timeoutMillis) {
        return new SseEmitter(timeoutMillis);
    }

    private void replayMissed(Subscriber subscriber, String lastEventId) {
        Long afterId = parseLastEventId(lastEventId);
        if (afterId == null) {
            return;
        }
        for (QueueStreamEvent missed : buffer.findEventsAfter(subscriber.departmentCodes(), afterId)) {
            sendOrDropSubscriber(subscriber, toSseEvent(missed));
        }
    }

    private static Long parseLastEventId(String lastEventId) {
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
    public void notifyEncounterQueued(QueueItemResponse event) {
        publish(buffer.appendQueuedEvent(event), event.departmentCode());
    }

    // ------------------------------------------------------------------
    // A doctor called a patient in
    // ------------------------------------------------------------------

    @Override
    public void notifyEncounterCalled(EncounterCalledEvent event) {
        publish(buffer.appendCalledEvent(event), event.departmentCode());
    }

    // ------------------------------------------------------------------
    // The system locked a visit left open for 24 hours
    // ------------------------------------------------------------------

    @Override
    public void notifyEncounterAutoLocked(EncounterAutoLockedEvent event) {
        publish(buffer.appendAutoLockedEvent(event), event.departmentCode());
    }

    /** Sends the event to the screens that may read the queue of the department. */
    private void publish(QueueStreamEvent streamEvent, String departmentCode) {
        for (Subscriber subscriber : subscribers) {
            if (subscriber.departmentCodes().contains(departmentCode)) {
                sendOrDropSubscriber(subscriber, toSseEvent(streamEvent));
            }
        }
    }

    private static SseEmitter.SseEventBuilder toSseEvent(QueueStreamEvent streamEvent) {
        return SseEmitter.event()
                .id(String.valueOf(streamEvent.id()))
                .name(streamEvent.sseName())
                .data(streamEvent.payload(), MediaType.APPLICATION_JSON);
    }

    void sendHeartbeat() {
        closeInvalid(clock.instant());
        for (Subscriber subscriber : subscribers) {
            sendOrDropSubscriber(subscriber, SseEmitter.event().comment("keep-alive"));
        }
    }

    /** Ends subscribers whose token expired or whose session was revoked. */
    public void closeInvalid(Instant now) {
        for (Subscriber subscriber : subscribers) {
            if (!subscriber.expiresAt().isAfter(now) || isRevoked(subscriber)) {
                subscribers.remove(subscriber);
                try {
                    subscriber.emitter().complete();
                } catch (RuntimeException ignored) {
                    // already finished
                }
            }
        }
    }

    private boolean isRevoked(Subscriber subscriber) {
        if (revocationStore == null || subscriber.sessionId() == null) {
            return false;
        }
        try {
            return revocationStore.isSessionRevoked(subscriber.sessionId());
        } catch (RuntimeException e) {
            log.warn("Could not check the session of a queue stream: {}", e.toString());
            return false;
        }
    }

    /** One broken connection never affects the others: it is dropped and the rest carry on. */
    private void sendOrDropSubscriber(Subscriber subscriber, SseEmitter.SseEventBuilder event) {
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

    private record Subscriber(SseEmitter emitter, String sessionId, Instant expiresAt, Set<String> departmentCodes) {
    }
}
