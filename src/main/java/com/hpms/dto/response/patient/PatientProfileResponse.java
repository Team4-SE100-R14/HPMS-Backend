package com.hpms.dto.response.patient;

import java.time.LocalDate;
import java.util.List;

/**
 * A patient's own profile as the portal shows it: who they are, how to reach them, their insurance and the drug
 * allergies on record. The citizen ID and the phone numbers are display-masked; revealing them is a separate call.
 * The health insurance number is shown as it is, since the patient is the owner of the data. A value that was never
 * recorded is {@code null}.
 */
public record PatientProfileResponse(
        String patientCode,
        String healthRecordId,
        String fullName,
        LocalDate dateOfBirth,
        String gender,
        String address,
        String citizenIdMasked,
        String phoneNumberMasked,
        EmergencyContact emergencyContact,
        String healthInsuranceNumber,
        LocalDate registrationDate,
        List<Allergy> allergies
) {

    public record EmergencyContact(String name, String phoneMasked) {
    }

    public record Allergy(String activeIngredient, String severity, String manifestation, LocalDate recordedDate) {
    }
}
