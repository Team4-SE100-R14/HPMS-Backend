package com.hpms.dto.response.encounter;

import java.time.Instant;

/**
 * Tells the front desk that the identity of a Code Red patient is about to be due. It carries no personal data of the
 * patient, only the temporary name, so it can be sent to a screen. {@code minutesLeft} is 0 when the time is up.
 */
public record IdentityDueResponse(
        String encounterId,
        String patientId,
        String temporaryName,
        Instant dueAt,
        long minutesLeft
) {
}
