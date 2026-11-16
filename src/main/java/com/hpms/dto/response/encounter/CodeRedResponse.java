package com.hpms.dto.response.encounter;

import java.time.Instant;

/**
 * What the staff member sees after starting a Code Red visit: the temporary patient the system created, the visit
 * and its place in the emergency queue. {@code notifyFailed} is true when the screens of the department could not be
 * told; the visit exists all the same and appears when they read the queue.
 */
public record CodeRedResponse(
        String encounterId,
        String patientId,
        String temporaryName,
        String patientCondition,
        String departmentCode,
        Integer queueNumber,
        Integer priorityLevel,
        String status,
        Instant createdAt,
        boolean notifyFailed
) {
}
