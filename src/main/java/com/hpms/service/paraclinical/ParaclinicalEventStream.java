package com.hpms.service.paraclinical;

import com.hpms.dto.response.paraclinical.OrderCompletedNotification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Real-time notice to the ordering doctor when every result of their order is in (REQ-PARAC-03), as server-sent
 * events. A doctor opens one stream when they start work and keeps it; each completed order of theirs arrives as one
 * event, and a comment line every 25 seconds keeps the connection alive through proxies.
 *
 * <p><b>Single node.</b> Streams live in this node's memory, so a doctor is only notified of orders completed on the
 * node they are connected to. With more than one node a shared channel (Redis pub/sub, which the application already
 * runs) must carry the events between nodes. Until then the screen must also be able to read the order
 * ({@code GET /encounters/{encounterId}/paraclinical-orders}), which is always correct; the event is a prompt to do so, never
 * the only way to find out.
 */
@Component
public class ParaclinicalEventStream {

    private static final Logger log = LoggerFactory.getLogger(ParaclinicalEventStream.class);

    /** A stream not renewed for this long is closed; the browser reconnects. */
    private static final long STREAM_TIMEOUT_MILLIS = Duration.ofMinutes(30).toMillis();
    /** Streams one doctor may hold (several tabs); the oldest is closed beyond this. */
    private static final int MAX_STREAMS_PER_USER = 5;
    private static final long HEARTBEAT_MILLIS = 25_000;

    private final Map<String, Deque<SseEmitter>> streamsByUser = new ConcurrentHashMap<>();

    /** Opens a stream for the doctor with this login account. */
    public SseEmitter subscribe(String userId) {
        SseEmitter emitter = new SseEmitter(STREAM_TIMEOUT_MILLIS);
        Deque<SseEmitter> streams = streamsByUser.computeIfAbsent(userId, key -> new ConcurrentLinkedDeque<>());
        streams.add(emitter);
        emitter.onCompletion(() -> remove(userId, emitter));
        emitter.onTimeout(emitter::complete);
        emitter.onError(error -> remove(userId, emitter));

        while (streams.size() > MAX_STREAMS_PER_USER) {
            SseEmitter oldest = streams.pollFirst();
            if (oldest != null) {
                oldest.complete();
            }
        }
        send(userId, emitter, SseEmitter.event().comment("connected"));
        return emitter;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderCompleted(ParaclinicalOrderCompletedEvent event) {
        Deque<SseEmitter> streams = streamsByUser.get(event.doctorUserId());
        if (streams == null) {
            return;
        }
        OrderCompletedNotification notification =
                new OrderCompletedNotification(event.orderId(), event.encounterId(), event.completedAt());
        for (SseEmitter emitter : List.copyOf(streams)) {
            send(event.doctorUserId(), emitter,
                    SseEmitter.event().name(OrderCompletedNotification.EVENT_NAME).data(notification));
        }
    }

    @Scheduled(fixedRate = HEARTBEAT_MILLIS)
    void heartbeat() {
        streamsByUser.forEach((userId, streams) -> {
            for (SseEmitter emitter : List.copyOf(streams)) {
                send(userId, emitter, SseEmitter.event().comment("keepalive"));
            }
        });
    }

    /** Number of open streams, for tests and diagnostics. */
    int openStreams() {
        return streamsByUser.values().stream().mapToInt(Deque::size).sum();
    }

    private void send(String userId, SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
        } catch (IOException | IllegalStateException closedByTheBrowser) {
            // the browser went away: forget the stream, nothing else to do
            remove(userId, emitter);
            log.debug("Dropped a closed paraclinical event stream");
        }
    }

    private void remove(String userId, SseEmitter emitter) {
        streamsByUser.computeIfPresent(userId, (key, streams) -> {
            streams.remove(emitter);
            return streams.isEmpty() ? null : streams;
        });
    }
}
