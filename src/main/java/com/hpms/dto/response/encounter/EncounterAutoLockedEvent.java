package com.hpms.dto.response.encounter;

import java.time.Instant;

/**
 * What the screens are told when the system locks a visit left open for 24 hours: which visit to mark as locked or
 * take off the list. Like a call, it carries no name of the patient.
 */
public record EncounterAutoLockedEvent(
        String encounterId,
        String departmentCode,
        Integer queueNumber,
        String previousStatus,
        Instant lockedAt
) {
}
