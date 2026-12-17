package com.hpms.service.encounter;

import com.hpms.dto.response.encounter.EncounterAutoLockedEvent;
import com.hpms.dto.response.encounter.EncounterCalledEvent;
import com.hpms.dto.response.encounter.QueueItemResponse;

import java.util.Collection;
import java.util.List;

/**
 * Remembers the last events of each queue for a short time, so that a screen whose connection dropped is sent what it
 * missed. It is a convenience and never the source of truth: the queue itself is read from the database.
 */
public interface QueueEventBuffer {

    /**
     * Gives the event its id and remembers it. Failing to remember is logged and does not fail the call (the screens
     * connected now still receive the event); failing to hand out an id does.
     *
     * @throws RuntimeException when no id could be assigned
     */
    QueueStreamEvent appendQueuedEvent(QueueItemResponse item);

    /** Same as {@link #appendQueuedEvent} for a patient a doctor called in; kept with the events of its department. */
    QueueStreamEvent appendCalledEvent(EncounterCalledEvent event);

    /** Same as {@link #appendQueuedEvent} for a visit the system locked; kept with the events of its department. */
    QueueStreamEvent appendAutoLockedEvent(EncounterAutoLockedEvent event);

    /** Remembered events of these departments with an id above {@code afterId}, oldest first; empty if unavailable. */
    List<QueueStreamEvent> findEventsAfter(Collection<String> departmentCodes, long afterId);
}
