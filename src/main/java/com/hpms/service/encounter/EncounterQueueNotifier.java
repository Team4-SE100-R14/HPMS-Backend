package com.hpms.service.encounter;

import com.hpms.dto.response.encounter.EncounterAutoLockedEvent;
import com.hpms.dto.response.encounter.EncounterCalledEvent;
import com.hpms.dto.response.encounter.QueueItemResponse;

/**
 * Tells the screens of a department that a patient joined its queue (real time, UC-ADM-03). What it sends is one line
 * of the queue, in the same shape {@code GET /queue} returns, so a screen adds it to its list as it is. The database stays the
 * source of truth: a screen that misses a message, or the server that restarts, reads the queue again and loses nothing.
 */
public interface EncounterQueueNotifier {

    /**
     * Called after the visit is committed, never inside its transaction. A failure must not undo the visit: the
     * caller reports it to the receptionist and carries on.
     *
     * @throws RuntimeException when the message could not be handed over
     */
    void notifyEncounterQueued(QueueItemResponse item);

    /**
     * Tells the screens of a department that a doctor called a patient in, by queue number. Called after the call is
     * committed, never inside its transaction, and a failure must not undo the call.
     *
     * @throws RuntimeException when the message could not be handed over
     */
    void notifyEncounterCalled(EncounterCalledEvent event);

    /**
     * Tells the screens of a department that the system locked a visit left open for 24 hours. Called after the lock is
     * committed, never inside its transaction, and a failure must not undo the lock.
     *
     * @throws RuntimeException when the message could not be handed over
     */
    void notifyEncounterAutoLocked(EncounterAutoLockedEvent event);
}
