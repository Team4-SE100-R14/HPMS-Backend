package com.hpms.service.encounter;

import com.hpms.dto.response.encounter.IdentityDueResponse;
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
    void queued(QueueItemResponse item);

    /**
     * Reminds the receptionists and the nurses of the emergency department that the identity of a Code Red patient is
     * about to be due. Sent to the screens connected now and not kept for replay: a screen that connects later reads
     * the due time from the list of visits without an identity.
     *
     * @throws RuntimeException when the message could not be handed over
     */
    void identityDue(IdentityDueResponse reminder);
}
