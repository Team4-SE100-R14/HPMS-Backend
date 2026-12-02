package com.hpms.service.encounter;

import com.hpms.constant.EncounterConstants;
import com.hpms.dto.response.encounter.EncounterCalledEvent;
import com.hpms.dto.response.encounter.QueueItemResponse;

import java.time.Instant;

/**
 * An event of the real-time stream: the message, the id a screen reports back in {@code Last-Event-ID}, and when it
 * was sent. Ids grow without gaps for one running system, so "everything after id 41" is well defined.
 *
 * <p>The message is one of two: a patient who joined a queue ({@code event}) or a patient a doctor called in
 * ({@code called}); the other is {@code null}. An event kept before the second kind existed has only {@code event}, so
 * it reads as a patient who joined a queue.
 */
public record QueueStreamEvent(long id, Instant at, QueueItemResponse event, EncounterCalledEvent called) {

    /** An event of a patient who joined a queue. */
    public QueueStreamEvent(long id, Instant at, QueueItemResponse event) {
        this(id, at, event, null);
    }

    /** The department whose queue the event is about. */
    public String departmentCode() {
        return called != null ? called.departmentCode() : event.departmentCode();
    }

    /** The name of the event on the stream, which tells a screen which of the two it is. */
    public String sseName() {
        return called != null ? EncounterConstants.CALLED_EVENT_NAME : EncounterConstants.QUEUED_EVENT_NAME;
    }

    /** The message itself, as it is sent in the data of the event. */
    public Object payload() {
        return called != null ? called : event;
    }
}
