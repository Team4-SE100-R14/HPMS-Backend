package com.hpms.service.encounter;

import com.hpms.constant.EncounterConstants;
import com.hpms.dto.response.encounter.EncounterAutoLockedEvent;
import com.hpms.dto.response.encounter.EncounterCalledEvent;
import com.hpms.dto.response.encounter.QueueItemResponse;

import java.time.Instant;

/**
 * An event of the real-time stream: the message, the id a screen reports back in {@code Last-Event-ID}, and when it
 * was sent. Ids grow without gaps for one running system, so "everything after id 41" is well defined.
 *
 * <p>The message is one of three: a patient who joined a queue ({@code event}), a patient a doctor called in
 * ({@code called}) or a visit the system locked ({@code autoLocked}); the others are {@code null}. An event kept before
 * the other kinds existed has only {@code event}, so it reads as a patient who joined a queue.
 */
public record QueueStreamEvent(long id, Instant at, QueueItemResponse event, EncounterCalledEvent called,
                               EncounterAutoLockedEvent autoLocked) {

    /** An event of a patient who joined a queue. */
    public QueueStreamEvent(long id, Instant at, QueueItemResponse event) {
        this(id, at, event, null, null);
    }

    /** An event of a patient a doctor called in. */
    public QueueStreamEvent(long id, Instant at, EncounterCalledEvent called) {
        this(id, at, null, called, null);
    }

    /** An event of a visit the system locked. */
    public QueueStreamEvent(long id, Instant at, EncounterAutoLockedEvent autoLocked) {
        this(id, at, null, null, autoLocked);
    }

    /** The department whose queue the event is about. */
    public String departmentCode() {
        if (autoLocked != null) {
            return autoLocked.departmentCode();
        }
        return called != null ? called.departmentCode() : event.departmentCode();
    }

    /** The name of the event on the stream, which tells a screen which of the three it is. */
    public String sseName() {
        if (autoLocked != null) {
            return EncounterConstants.AUTO_LOCKED_EVENT_NAME;
        }
        return called != null ? EncounterConstants.CALLED_EVENT_NAME : EncounterConstants.QUEUED_EVENT_NAME;
    }

    /** The message itself, as it is sent in the data of the event. */
    public Object payload() {
        if (autoLocked != null) {
            return autoLocked;
        }
        return called != null ? called : event;
    }
}
