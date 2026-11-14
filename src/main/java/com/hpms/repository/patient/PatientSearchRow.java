package com.hpms.repository.patient;

import java.time.LocalDate;

/**
 * One row of a patient lookup: the patient's display data and the code of their health record, read in a single
 * query. {@code citizenId} and {@code phoneNumber} are the stored ciphertext and never leave the service: it turns
 * them into their partly hidden form before anything is returned.
 */
public record PatientSearchRow(
        String patientId,
        String healthRecordId,
        String fullName,
        LocalDate dateOfBirth,
        String gender,
        String citizenId,
        String phoneNumber,
        LocalDate registrationDate
) {
}
