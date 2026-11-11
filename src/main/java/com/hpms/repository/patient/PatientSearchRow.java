package com.hpms.repository.patient;

import java.time.LocalDate;

/**
 * One row of a patient lookup: the patient's display data and the code of their health record, read in a single
 * query. Only masked identity values are selected, so no ciphertext is loaded by a search.
 */
public record PatientSearchRow(
        String patientId,
        String healthRecordId,
        String fullName,
        LocalDate dateOfBirth,
        String gender,
        String citizenIdMasked,
        String phoneNumberMasked,
        LocalDate registrationDate
) {
}
