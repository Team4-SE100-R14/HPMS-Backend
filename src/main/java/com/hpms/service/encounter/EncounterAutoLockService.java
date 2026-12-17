package com.hpms.service.encounter;

/** Closes the outpatient visits nobody finished within 24 hours of the reception. */
public interface EncounterAutoLockService {

    /**
     * Locks every visit that is still open 24 hours after the reception, whether the patient is waiting, being
     * examined or awaiting results, and cancels the prescription it still has in draft. A locked prescription and the
     * paraclinical orders are left as they are. A visit that is busy or fails is left for the next run and does not
     * stop the others. The screens of the department are told of each locked visit; failing to tell them undoes nothing.
     *
     * @return the number of visits locked by this run
     */
    int lockOverdueEncounters();
}
