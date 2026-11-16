package com.hpms.dto.response.encounter;

import com.hpms.repository.consultation.EncounterQueueRow;

import java.time.Instant;
import java.time.LocalDate;

/**
 * One waiting visit in a department's queue. It holds no citizen ID, phone number or address: queues are shown on
 * screens in public areas of the hospital.
 */
public record QueueItemResponse(
        String encounterId,
        String patientId,
        String patientName,
        LocalDate patientDateOfBirth,
        String patientGender,
        String chiefComplaint,
        String acuityCategory,
        Integer priorityLevel,
        Integer queueNumber,
        String departmentCode,
        String departmentName,
        String status,
        Instant createdAt,
        LocalDate queueDate
) {

    public static QueueItemResponse from(EncounterQueueRow row) {
        return new QueueItemResponse(row.encounterId(), row.patientId(), row.patientName(),
                row.patientDateOfBirth(), row.patientGender(), row.chiefComplaint(), row.acuityCategory(),
                row.priorityLevel(), row.queueNumber(), row.departmentCode(), row.departmentName(), row.status(),
                row.createdAt(), row.queueDate());
    }
}
