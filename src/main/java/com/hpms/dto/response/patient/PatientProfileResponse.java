package com.hpms.dto.response.patient;

import java.time.LocalDate;
import java.util.List;

/**
 * A patient's own profile as the portal shows it: who they are, how to reach them, their insurance, the drug
 * allergies and the past and ongoing conditions on record. The citizen ID and the phone numbers are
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
        List<MedicalHistoryItem> medicalHistory,
        String avatarUrl,
        String bloodType,
        String rhFactor
) {

    public PatientProfileResponse(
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
            List<MedicalHistoryItem> medicalHistory
    ) {
        this(patientCode, healthRecordId, fullName, dateOfBirth, gender, address, citizenIdMasked, phoneNumberMasked,
                emergencyContact, healthInsuranceNumber, registrationDate, allergies, medicalHistory, null, null, null);
    }

    public PatientProfileResponse(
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
            List<MedicalHistoryItem> medicalHistory,
            String avatarUrl
    ) {
        this(patientCode, healthRecordId, fullName, dateOfBirth, gender, address, citizenIdMasked, phoneNumberMasked,
                emergencyContact, healthInsuranceNumber, registrationDate, allergies, medicalHistory, avatarUrl,
                null, null);
    }

    public record EmergencyContact(String name, String phoneMasked) {
    }

    public record Allergy(String activeIngredient, String severity, String manifestation, LocalDate recordedDate) {
    }

    /**
     * A past or ongoing condition of the health record; {@code status} is ONGOING, PAST or TREATED. The code is empty
     * when the doctor chose none, and {@code chronicDisease} is what the ICD-10 catalog says of it. The doctor's
     * notes on the condition are not part of it.
     */
    public record MedicalHistoryItem(String icd10Code, String conditionName, LocalDate diagnosisDate, String status,
                                     boolean chronicDisease) {
    }
}
