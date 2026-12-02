package com.hpms.dto.response.encounter;

import java.time.Instant;

/**
 * The visit a doctor has called in: it is now in progress, with the doctor and the time it started.
 * {@code notifyFailed} is {@code true} when the screens could not be told; the visit stays called in.
 */
public record CalledEncounterResponse(
        String encounterId,
        String status,
        String patientId,
        String departmentCode,
        Integer queueNumber,
        Doctor doctor,
        Instant startedAt,
        boolean notifyFailed
) {

    public record Doctor(String staffId, String fullName) {
    }
}
