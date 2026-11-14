package com.hpms.repository.patient;

import java.time.LocalDate;

/**
 * Display data of one patient and the code of their health record, read in one query. {@code citizenId},
 * {@code phoneNumber} and {@code emergencyContactPhone} are the stored ciphertext and never leave the service: it
 * turns them into their partly hidden form before anything is returned or cached.
 */
public record PatientDetailRow(
        String patientId,
        String healthRecordId,
        String fullName,
        LocalDate dateOfBirth,
        String gender,
        String citizenId,
        String phoneNumber,
        String emergencyContactName,
        String emergencyContactPhone,
        LocalDate registrationDate
) {
}
