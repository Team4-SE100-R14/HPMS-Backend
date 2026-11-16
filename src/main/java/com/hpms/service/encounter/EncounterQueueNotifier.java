package com.hpms.service.encounter;

/**
 * Tells the screens of a department that a patient joined its queue (real time, UC-ADM-03). The database stays the
 * source of truth: a screen that misses a message, or the server that restarts, reads the queue again and loses nothing.
 */
public interface EncounterQueueNotifier {

    /**
     * Called after the visit is committed, never inside its transaction. A failure must not undo the visit: the
     * caller reports it to the receptionist and carries on.
     *
     * @throws RuntimeException when the message could not be handed over
     */
    void queued(EncounterQueuedEvent event);
}
