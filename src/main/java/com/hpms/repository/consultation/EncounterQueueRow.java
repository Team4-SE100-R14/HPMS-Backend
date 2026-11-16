package com.hpms.repository.consultation;

import java.time.Instant;
import java.time.LocalDate;

/**
 * One waiting visit as a queue shows it, read in one query together with the patient it belongs to. It carries no
 * citizen ID, phone number or address: a queue is displayed on screens that may be left unattended.
 */
public record EncounterQueueRow(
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
}
