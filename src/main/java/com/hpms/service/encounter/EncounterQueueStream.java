package com.hpms.service.encounter;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;

/**
 * The real-time channel of the reception queues (Server-Sent Events). A screen gets the events of the queues its user
 * may read, and the stream ends when the access token that opened it expires; the screen then refreshes the token and
 * connects again with {@code Last-Event-ID}.
 */
public interface EncounterQueueStream {

    /**
     * Opens a stream for the caller.
     *
     * @param sessionId      login session of the token, so the stream can be closed when its workstation locks
     * @param tokenExpiresAt when the access token of the request expires; the stream is closed at that moment
     * @param lastEventId    id of the last event the screen received, or {@code null} for a first connection; events
     *                       after it that are still remembered are sent first
     * @throws com.hpms.exception.AppException {@code ENC_005} when the caller's role may not read a queue
     */
    SseEmitter openQueueStream(Caller caller, String sessionId, Instant tokenExpiresAt, String lastEventId);

    /** Closes every open stream of a login session. */
    void closeSessionStreams(String sessionId);
}
