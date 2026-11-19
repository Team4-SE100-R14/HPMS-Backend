package com.hpms.dto.response.patient;

import java.time.LocalDate;

/**
 * One patient as the front desk sees them. Every identifying number (CCCD, phone, emergency phone) is display-masked,
 * and nothing that is protected at rest (address, insurance number, ciphertext) is included, so this object is safe
 * to keep in a cache. Revealing a full value is a separate, audited call (unmask).
 */
public record PatientDetailResponse(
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
