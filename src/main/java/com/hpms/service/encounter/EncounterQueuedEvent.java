package com.hpms.service.encounter;

import java.time.Instant;

/**
 * What the screens of a department are told when a patient joins its queue. Like the queue itself it carries no
 * citizen ID, phone number or address.
 */
public record EncounterQueuedEvent(
        String encounterId,
        String patientId,
        String patientName,
        String chiefComplaint,
        String acuityCategory,
        int priorityLevel,
        int queueNumber,
        String departmentCode,
        String departmentName,
        Instant createdAt
) {
}
