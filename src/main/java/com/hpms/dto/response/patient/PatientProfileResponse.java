package com.hpms.dto.response.patient;

import java.time.LocalDate;
import java.util.List;

/**
 * A patient's own profile as the portal shows it: who they are, how to reach them, their insurance, the drug
 * allergies and the ongoing chronic diseases on record. The citizen ID and the phone numbers are
 * display-masked; revealing them is a separate call. The health insurance number is shown as it is, since the
 * patient is the owner of the data. A value that was never recorded is {@code null}; a list with nothing in it is
 * empty.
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
        List<Allergy> allergies,
        List<ChronicCondition> chronicConditions
) {

    public record EmergencyContact(String name, String phoneMasked) {
    }

    public record Allergy(String activeIngredient, String severity, String manifestation, LocalDate recordedDate) {
    }

    /**
     * An ongoing condition of the health record whose ICD-10 code the catalog marks as chronic. The record keeps one
     * diagnosis date, so the first and the last are the same.
     */
    public record ChronicCondition(String icd10Code, String diseaseName, LocalDate firstDiagnosedDate,
                                   LocalDate lastDiagnosedDate) {
    }
}
