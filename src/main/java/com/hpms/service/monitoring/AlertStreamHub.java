package com.hpms.service.monitoring;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.MonitoringConstants;
import com.hpms.service.security.token.TokenRevocationStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * The open alert streams of this node and what is sent on them (UC-REC-05.3.a, 05.3.d). A stream belongs to the wards
 * of the token it was opened with and ends when that token expires or its session is revoked, so a user whose
 * assignment changed or who logged out stops receiving at once or within the token's life.
 *
 * <p><b>Order.</b> A stream is registered before its replay is read, so no alert can fall between the two; the replay
 * and the live frames of one stream are sent under that stream's lock, and a frame whose id is not above the last one
 * sent is skipped, so the client sees every alert once and in order.
 *
 * <p><b>Single node.</b> Like the paraclinical stream this lives in the memory of the node; with more nodes the frames
 * would have to travel through Redis pub/sub. The replay buffer is already shared.
 */
@Component
public class AlertStreamHub {

    private static final Logger log = LoggerFactory.getLogger(AlertStreamHub.class);

    private static final int MAX_REMEMBERED_IDS = 2048;

    private static final class Subscription {
        final String userId;
        final String sessionId;
        final Set<String> wards;
        final Instant expiresAt;
        final SseEmitter emitter;
        /** Event id already received before connecting (Last-Event-ID); ids at or below it are never re-sent. */
        final long replayFloor;
        /** Exact event ids already sent on this stream; deduplicates without dropping out-of-order arrivals. */
        final LinkedHashSet<Long> sentIds = new LinkedHashSet<>();

        Subscription(String userId, String sessionId, Set<String> wards, Instant expiresAt, SseEmitter emitter,
                     long replayFloor) {
            this.userId = userId;
            this.sessionId = sessionId;
            this.wards = wards;
            this.expiresAt = expiresAt;
            this.emitter = emitter;
            this.replayFloor = replayFloor;
        }

        boolean alreadySent(Long id) {
            return id != null && (id <= replayFloor || sentIds.contains(id));
        }

        void recordSent(Long id) {
            if (id == null) {
                return;
            }
            sentIds.add(id);
            while (sentIds.size() > MAX_REMEMBERED_IDS) {
                Iterator<Long> oldest = sentIds.iterator();
                oldest.next();
                oldest.remove();
            }
        }
    }

    private final Map<String, Deque<Subscription>> streamsByUser = new ConcurrentHashMap<>();
    private final AlertReplayBuffer replayBuffer;
    private final TokenRevocationStore revocationStore;
    private final Clock clock;

    public AlertStreamHub(AlertReplayBuffer replayBuffer, TokenRevocationStore revocationStore, Clock clock) {
        this.replayBuffer = replayBuffer;
        this.revocationStore = revocationStore;
        this.clock = clock;
    }

    /**
     * Opens a stream for the wards of a token. With {@code lastEventId} the alerts broadcast after it are replayed
     * first; when they may not cover the gap a {@code RESYNC} frame follows.
     */
    public SseEmitter subscribe(String userId, String sessionId, Collection<String> wards, Instant tokenExpiresAt,
                                Long lastEventId) {
        // 1. The connection lives as long as the token it was opened with: when that time is up, the emitter times out
        //    and the client must refresh its token and connect again (with Last-Event-ID).
        Instant now = clock.instant();
        Instant expiresAt = tokenExpiresAt != null ? tokenExpiresAt : now.plus(AuthConstants.ACCESS_TOKEN_TTL);
        SseEmitter emitter = createEmitter(Math.max(1, Duration.between(now, expiresAt).toMillis()));
        // replayFloor is the Last-Event-ID reported at connect; sentIds deduplicates live & replayed frames without
        // dropping out-of-order ids arriving from concurrent evaluation workers.
        Subscription subscription = new Subscription(userId, sessionId, Set.copyOf(wards), expiresAt, emitter,
                lastEventId == null ? -1 : lastEventId);

        emitter.onCompletion(() -> remove(subscription));
        emitter.onTimeout(emitter::complete);
        emitter.onError(error -> remove(subscription));

        // 2. Register the connection BEFORE reading the replay, so an alert that arrives meanwhile is not lost, and do
        //    it while holding the connection's lock. A live broadcast that finds the connection then waits until the
        //    replay is done; otherwise it could send alert #10 first, and the replay would skip #9 as "already sent".
        Deque<Subscription> streams = streamsByUser.computeIfAbsent(userId, key -> new ConcurrentLinkedDeque<>());
        synchronized (subscription) {
            streams.add(subscription);
            send(subscription, SseEmitter.event().comment("connected"));
            if (lastEventId != null) {
                replay(subscription, lastEventId, now);
            }
        }

        // 3. One user may keep a few screens open; beyond that the oldest connection is closed.
        while (streams.size() > MonitoringConstants.MAX_STREAMS_PER_USER) {
            Subscription oldest = streams.pollFirst();
            if (oldest != null) {
                oldest.emitter.complete();
            }
        }
        return emitter;
    }

    /**
     * Sends a frame to every stream of the ward. {@code id} is the event id of an alert, or null for a frame that is
     * not kept for replay.
     */
    public void broadcast(String ward, Long id, String eventName, String json) {
        for (Deque<Subscription> streams : streamsByUser.values()) {
            for (Subscription subscription : List.copyOf(streams)) {
                if (!subscription.wards.contains(ward)) {
                    continue;
                }
                synchronized (subscription) {
                    // already sent to this client (for example while it was being replayed): do not send it twice,
                    // but still deliver lower ids that arrive out of order from concurrent workers
                    if (subscription.alreadySent(id)) {
                        continue;
                    }
                    if (send(subscription, frame(id, eventName, json))) {
                        subscription.recordSent(id);
                    }
                }
            }
        }
    }

    @Scheduled(fixedRate = MonitoringConstants.HEARTBEAT_MILLIS)
    void heartbeat() {
        closeInvalid(clock.instant());
        streamsByUser.values().forEach(streams -> {
            for (Subscription subscription : List.copyOf(streams)) {
                synchronized (subscription) {
                    send(subscription, SseEmitter.event().comment("ping"));
                }
            }
        });
    }

    /** Ends the streams whose token has expired or whose session was revoked (logout, reuse of a refresh token). */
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

    /** Ends the streams opened by a session, for example when its workstation is locked. */
    public void closeSession(String sessionId) {
        if (sessionId == null) {
            return;
        }
        streamsByUser.values().forEach(streams -> {
            for (Subscription subscription : List.copyOf(streams)) {
                if (sessionId.equals(subscription.sessionId)) {
                    remove(subscription);
                    subscription.emitter.complete();
                }
            }
        });
    }

    /** Overridable for unit tests to inspect emitted SSE frames. */
    protected SseEmitter createEmitter(long timeoutMillis) {
        return new SseEmitter(timeoutMillis);
    }

    /** Number of open streams, for tests and diagnostics. */
    public int openStreams() {
        return streamsByUser.values().stream().mapToInt(Deque::size).sum();
    }

    private void replay(Subscription subscription, long lastEventId, Instant now) {
        try {
            AlertReplayBuffer.Replay replay = replayBuffer.replay(subscription.wards, lastEventId, now);
            for (AlertReplayBuffer.BufferedEvent event : replay.events()) {
                if (!subscription.alreadySent(event.sequence())
                        && send(subscription, frame(event.sequence(), MonitoringConstants.EVENT_CLINICAL_ALERT,
                        event.json()))) {
                    subscription.recordSent(event.sequence());
                }
            }
            if (!replay.complete()) {
                send(subscription, frame(null, MonitoringConstants.EVENT_RESYNC, MonitoringConstants.RESYNC_DATA));
            }
        } catch (RuntimeException e) {
            // the replay buffer is unreachable: tell the client to catch up from the database instead
            log.error("Could not replay the alert replay buffer", e);
            send(subscription, frame(null, MonitoringConstants.EVENT_RESYNC, MonitoringConstants.RESYNC_DATA));
        }
    }

    private boolean isRevoked(Subscription subscription) {
        try {
            return subscription.sessionId != null && revocationStore.isSessionRevoked(subscription.sessionId);
        } catch (RuntimeException e) {
            log.warn("Could not check the session of an alert stream: {}", e.toString());
            return false;
        }
    }

    private static SseEmitter.SseEventBuilder frame(Long id, String eventName, String json) {
        SseEmitter.SseEventBuilder frame = SseEmitter.event();
        if (id != null) {
            frame.id(String.valueOf(id));
        }
        return frame.name(eventName).data(json);
    }

    private boolean send(Subscription subscription, SseEmitter.SseEventBuilder frame) {
        try {
            subscription.emitter.send(frame);
            return true;
        } catch (IOException | IllegalStateException closedByTheBrowser) {
            remove(subscription);
            log.debug("Dropped a closed alert stream");
            return false;
        }
    }

    private void remove(Subscription subscription) {
        streamsByUser.computeIfPresent(subscription.userId, (key, streams) -> {
            streams.remove(subscription);
            return streams.isEmpty() ? null : streams;
        });
    }
}
