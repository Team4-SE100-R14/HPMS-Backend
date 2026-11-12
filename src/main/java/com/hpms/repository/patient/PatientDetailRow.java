package com.hpms.repository.patient;

import java.time.LocalDate;

/**
 * Display data of one patient and the code of their health record, read in one query. Only masked identity values
 * are selected, so no ciphertext is loaded.
 */
public record PatientDetailRow(
        String patientId,
        String healthRecordId,
        String fullName,
        LocalDate dateOfBirth,
        String gender,
        String citizenIdMasked,
        String phoneNumberMasked,
        String emergencyContactName,
        String emergencyContactPhoneMasked,
        LocalDate registrationDate
) {
}
