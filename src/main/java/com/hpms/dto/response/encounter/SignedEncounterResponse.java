package com.hpms.dto.response.encounter;

import java.time.Instant;

/**
 * An encounter after sign-off: completed and locked, with who signed it and when.
 */
public record SignedEncounterResponse(
        String encounterId,
        String status,
        boolean locked,
        String treatmentConclusion,
        Instant completedAt,
        String signedByStaffId
) {
}
