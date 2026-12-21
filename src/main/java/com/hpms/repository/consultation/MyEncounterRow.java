package com.hpms.repository.consultation;

import java.time.Instant;
import java.time.LocalDate;

/**
 * One visit a doctor has open, read in one query together with its patient. It carries no citizen ID, phone number or
 * address: the doctor only needs to recognise the patient to open the visit again.
 */
public record MyEncounterRow(
        String encounterId,
        String status,
        String patientId,
        String patientName,
        LocalDate patientDateOfBirth,
        String patientGender,
        String chiefComplaint,
        Integer queueNumber,
        String departmentCode,
        Instant startedAt,
        String issuedTransferId
) {
}
