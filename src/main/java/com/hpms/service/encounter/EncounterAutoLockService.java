package com.hpms.service.encounter;

/**
 * Locks visits that were never signed (US-02.5). A visit left unfinished for more than 24 hours from its reception
 * becomes completed with the note {@code AUTO_LOCKED_24H_INACTIVITY}, read-only, and the prescription drafts it still
 * has are cancelled. This also frees the patient: a patient has one open visit at a time, so a forgotten visit would
 * otherwise keep them from being registered again.
 */
public interface EncounterAutoLockService {

    /**
     * Locks every visit that is past the limit, in batches (one transaction per batch, so a long backlog never holds
     * one long transaction). Every lock is audited as {@code AUTO_LOCK} with no user, because the system did it.
     *
     * @return how many visits were locked
     */
    int lockExpired();
}
