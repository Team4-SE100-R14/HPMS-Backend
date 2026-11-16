package com.hpms.repository.consultation;

import java.time.Instant;
import java.util.List;

/**
 * Picks the Code Red visits that the front desk has to be reminded about, and marks them as reminded in the same step.
 */
public interface CodeRedReminderRepository {

    /**
     * Marks as reminded, and returns, the Code Red visits that began at or before {@code startedBefore}, whose patient
     * is still temporary and that were not reminded before. A visit is returned once only, even when several
     * application nodes ask at the same moment. Joins the transaction of the caller, which must commit for the mark to
     * stay.
     */
    List<DueIdentity> claimDue(Instant startedBefore, Instant now);

    /** A visit whose identity is about to be due. */
    record DueIdentity(String encounterId, String patientId, String temporaryName, Instant startedAt) {
    }
}
