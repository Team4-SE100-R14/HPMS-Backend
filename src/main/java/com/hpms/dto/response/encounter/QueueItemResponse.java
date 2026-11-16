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
 *
 * <p>{@code codeRed} is true for a visit that entered through Code Red and is shown first. The age and gender of a
 * patient whose identity is not known yet are {@code null}, because the stored values are placeholders.
 */
public record QueueItemResponse(
        String encounterId,
        String patientId,
        String patientName,
        Integer patientAge,
        String patientGender,
        String chiefComplaint,
        Integer priorityLevel,
        Integer queueNumber,
        LocalDate queueDate,
        String departmentCode,
        String status,
        Instant createdAt,
        boolean codeRed
) {

    /** @param today the hospital's calendar day, the one the age is counted on */
    public static QueueItemResponse from(EncounterQueueRow row, LocalDate today) {
        Integer age = row.patientTemporary() ? null : Period.between(row.patientDateOfBirth(), today).getYears();
        String gender = row.patientTemporary() ? null : row.patientGender();
        return new QueueItemResponse(row.encounterId(), row.patientId(), row.patientName(), age, gender,
                row.chiefComplaint(), row.priorityLevel(), row.queueNumber(), row.queueDate(), row.departmentCode(),
                row.status(), row.createdAt(), row.codeRed());
    }
}
