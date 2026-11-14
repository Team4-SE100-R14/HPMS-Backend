package com.hpms.dto.response.patient;

import java.time.LocalDate;

/**
 * A patient as shown to the front desk: identifiers for the next step (visit intake) and the
 * display-masked identity values to verify the right person. Plaintext CCCD and phone never appear here.
 */
public record PatientSummaryResponse(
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
