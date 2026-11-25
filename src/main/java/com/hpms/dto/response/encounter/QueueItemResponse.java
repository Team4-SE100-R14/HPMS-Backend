package com.hpms.dto.response.encounter;

import com.hpms.repository.consultation.EncounterQueueRow;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;

/**
 * One waiting visit in a department's queue. A queue is shown on screens in public areas of the hospital, so it holds
 * only what is needed to call the patient: no citizen ID, phone number or address, and the age instead of the date of
 * birth.
 *
 * <p>{@code priorityLevel} says the classification (1 emergency, 2 any other visit); the department's name is for the
 * screen to show from {@code departmentCode}.
 */
public record QueueItemResponse(
        String encounterId,
        String patientId,
        String patientName,
        int patientAge,
        String patientGender,
        String chiefComplaint,
        Integer priorityLevel,
        Integer queueNumber,
        LocalDate queueDate,
        String departmentCode,
        String status,
        Instant createdAt
) {

    /** @param ageDay the hospital's calendar day, the one the age is counted on */
    public static QueueItemResponse fromRow(EncounterQueueRow row, LocalDate ageDay) {
        return new QueueItemResponse(row.encounterId(), row.patientId(), row.patientName(),
                Period.between(row.patientDateOfBirth(), ageDay).getYears(), row.patientGender(), row.chiefComplaint(),
                row.priorityLevel(), row.queueNumber(), row.queueDate(), row.departmentCode(), row.status(),
                row.createdAt());
    }
}
