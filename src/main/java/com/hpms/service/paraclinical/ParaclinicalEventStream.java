package com.hpms.service.paraclinical;

import com.hpms.constant.AuthConstants;
import com.hpms.dto.response.paraclinical.OrderCompletedNotification;
import com.hpms.service.security.token.TokenRevocationStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Real-time notice to the ordering doctor when every result of their order is in (REQ-PARAC-03), as server-sent
 * events. A doctor opens one stream whose lifetime matches the access token it was opened with; each completed order
 * arrives as one event, and a comment line every 25 seconds checks session validity and keeps the connection alive.
 */
@Component
public class ParaclinicalEventStream {

    private static final Logger log = LoggerFactory.getLogger(ParaclinicalEventStream.class);

    /** Streams one doctor may hold (several tabs); the oldest is closed beyond this. */
    private static final int MAX_STREAMS_PER_USER = 5;
    private static final long HEARTBEAT_MILLIS = 25_000;

    private static final class Subscription {
        final String userId;
        final String sessionId;
        final Instant expiresAt;
        final SseEmitter emitter;

        Subscription(String userId, String sessionId, Instant expiresAt, SseEmitter emitter) {
            this.userId = userId;
            this.sessionId = sessionId;
            this.expiresAt = expiresAt;
            this.emitter = emitter;
        }
    }

    private final Map<String, Deque<Subscription>> streamsByUser = new ConcurrentHashMap<>();
    private final TokenRevocationStore revocationStore;
    private final Clock clock;

    @Autowired
    public ParaclinicalEventStream(TokenRevocationStore revocationStore, Clock clock) {
        this.revocationStore = revocationStore;
        this.clock = clock;
    }

    /** Opens a stream tied to the caller's session and access-token lifetime. */
    public SseEmitter subscribe(String userId, String sessionId, Instant tokenExpiresAt) {
        Instant now = clock.instant();
        Instant expiresAt = tokenExpiresAt != null ? tokenExpiresAt : now.plus(AuthConstants.ACCESS_TOKEN_TTL);
        long timeoutMillis = Math.max(1L, Duration.between(now, expiresAt).toMillis());
        SseEmitter emitter = new SseEmitter(timeoutMillis);
        Subscription subscription = new Subscription(userId, sessionId, expiresAt, emitter);
        Deque<Subscription> streams = streamsByUser.computeIfAbsent(userId, key -> new ConcurrentLinkedDeque<>());
        streams.add(subscription);
        emitter.onCompletion(() -> remove(subscription));
        emitter.onTimeout(emitter::complete);
        emitter.onError(error -> remove(subscription));

        while (streams.size() > MAX_STREAMS_PER_USER) {
            Subscription oldest = streams.pollFirst();
            if (oldest != null) {
                oldest.emitter.complete();
            }
        }
        send(subscription, SseEmitter.event().comment("connected"));
        return emitter;
    }

    /** Backwards-compatible overload without explicit session/expiry metadata. */
    public SseEmitter subscribe(String userId) {
        return subscribe(userId, null, null);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderCompleted(ParaclinicalOrderCompletedEvent event) {
        Deque<Subscription> streams = streamsByUser.get(event.doctorUserId());
        if (streams == null) {
            return;
        }
        OrderCompletedNotification notification =
                new OrderCompletedNotification(event.orderId(), event.encounterId(), event.completedAt());
        for (Subscription subscription : List.copyOf(streams)) {
            send(subscription, SseEmitter.event().name(OrderCompletedNotification.EVENT_NAME).data(notification));
        }
    }

    @Scheduled(fixedRate = HEARTBEAT_MILLIS)
    void heartbeat() {
        closeInvalid(clock.instant());
        streamsByUser.values().forEach(streams -> {
            for (Subscription subscription : List.copyOf(streams)) {
                send(subscription, SseEmitter.event().comment("keepalive"));
            }
        });
    }

    /** Ends streams whose token expired or whose session was revoked (logout or token reuse). */
    public void closeInvalid(Instant now) {
        streamsByUser.values().forEach(streams -> {
            for (Subscription subscription : List.copyOf(streams)) {
                if (!subscription.expiresAt.isAfter(now) || isRevoked(subscription)) {
                    remove(subscription);
                    subscription.emitter.complete();
                }
            }
        });
    }

    /** Ends every stream belonging to a session (e.g. workstation lock). */
    public void closeSession(String sessionId) {
        if (sessionId == null) {
            return;
        }
        streamsByUser.values().forEach(streams -> {
            for (Subscription subscription : List.copyOf(streams)) {
                if (Objects.equals(sessionId, subscription.sessionId)) {
                    remove(subscription);
                    subscription.emitter.complete();
                }
            }
        });
    }

    /** Number of open streams, for tests and diagnostics. */
    public int openStreams() {
        return streamsByUser.values().stream().mapToInt(Deque::size).sum();
    }

    private boolean isRevoked(Subscription subscription) {
        if (revocationStore == null || subscription.sessionId == null) {
            return false;
        }
        try {
            return revocationStore.isSessionRevoked(subscription.sessionId);
        } catch (RuntimeException e) {
            log.warn("Could not check the session of a paraclinical stream: {}", e.toString());
            return false;
        }
    }

    private void send(Subscription subscription, SseEmitter.SseEventBuilder event) {
        try {
            subscription.emitter.send(event);
        } catch (IOException | IllegalStateException closedByTheBrowser) {
            // the browser went away: forget the stream, nothing else to do
            remove(subscription);
            log.debug("Dropped a closed paraclinical event stream");
        }
    }

    private void remove(Subscription subscription) {
        streamsByUser.computeIfPresent(subscription.userId, (key, streams) -> {
            streams.remove(subscription);
            return streams.isEmpty() ? null : streams;
        });
    }
}
