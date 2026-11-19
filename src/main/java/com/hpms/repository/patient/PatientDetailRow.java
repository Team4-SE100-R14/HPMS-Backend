package com.hpms.repository.patient;

import java.time.LocalDate;

/**
 * Display data of one patient and the code of their health record, read in one query. {@code citizenId},
 * {@code phoneNumber} and {@code emergencyContactPhone} are the stored ciphertext and never leave the service: it
 * turns them into their partly hidden form before anything is returned or cached. {@code temporary} marks a patient
 * created for a Code Red visit whose identity is not entered yet: the date of birth, gender and phone numbers stored
 * for them are placeholders.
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
        LocalDate registrationDate,
        boolean temporary
) {
}
