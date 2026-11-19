package com.hpms.dto.response.patient;

import java.time.LocalDate;

/**
 * One patient as the front desk sees them. Every identifying number (CCCD, phone, emergency phone) is display-masked,
 * and nothing that is protected at rest (address, insurance number, ciphertext) is included, so this object is safe
 * to keep in a cache. Revealing a full value is a separate, audited call (unmask).
 *
 * <p>{@code temporary} is true for a patient created by a Code Red visit whose identity is not entered yet. Everything
 * the system would have had to make up for them (date of birth, gender, phone numbers, contact) is {@code null}
 * instead of a placeholder, so a screen never shows an invented value as if it were real.
 */
public record PatientDetailResponse(
        String patientId,
        String healthRecordId,
        String fullName,
        boolean temporary,
        LocalDate dateOfBirth,
        String gender,
        String citizenIdMasked,
        String phoneNumberMasked,
        String emergencyContactName,
        String emergencyContactPhoneMasked,
        LocalDate registrationDate
) {
}
