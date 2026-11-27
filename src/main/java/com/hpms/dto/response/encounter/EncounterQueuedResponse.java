package com.hpms.dto.response.encounter;

import java.time.Instant;

/**
 * Result of the reception: the visit and the place of the patient in the queue.
 *
 * @param notifyFailed {@code true} when the department's screens could not be told about the new patient (the visit
 *                     is saved all the same); the receptionist then tells the department by hand
 */
public record EncounterQueuedResponse(
        String encounterId,
        String patientId,
        String departmentCode,
        String departmentName,
        String acuityCategory,
        int priorityLevel,
        int queueNumber,
        String status,
        Instant createdAt,
        boolean notifyFailed
) {
}
