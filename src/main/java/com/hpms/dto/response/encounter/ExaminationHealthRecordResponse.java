package com.hpms.dto.response.encounter;

import com.hpms.repository.patient.DrugAllergyRow;
import com.hpms.repository.patient.MedicalHistoryRow;

import java.time.LocalDate;
import java.util.List;

/**
 * What the examining doctor reads of the patient's lifetime health record: the drug allergies (the most severe
 * first) and the past and ongoing conditions (the ones still going on first). All of it is what doctors entered in the
 * record. A list with nothing in it is empty. Nothing that identifies or reaches the
 * patient (citizen ID, phone numbers, insurance) is part of it.
 */
public record ExaminationHealthRecordResponse(
        String encounterId,
        String patientId,
        String healthRecordId,
        String healthRecordStatus,
        String healthRecordLockReason,
        String bloodType,
        String rhFactor,
        List<Allergy> allergies,
        List<MedicalHistoryItem> medicalHistory
) {
    public ExaminationHealthRecordResponse(
            String encounterId,
            String patientId,
            String healthRecordId,
            List<Allergy> allergies,
            List<MedicalHistoryItem> medicalHistory
    ) {
        this(encounterId, patientId, healthRecordId, "ACTIVE", null, null, null, allergies, medicalHistory);
    }

    public ExaminationHealthRecordResponse(
            String encounterId,
            String patientId,
            String healthRecordId,
            String healthRecordStatus,
            String healthRecordLockReason,
            List<Allergy> allergies,
            List<MedicalHistoryItem> medicalHistory
    ) {
        this(encounterId, patientId, healthRecordId, healthRecordStatus, healthRecordLockReason,
                null, null, allergies, medicalHistory);
    }

    /** An allergy that still applies; {@code severity} is MILD, MODERATE, SEVERE or ANAPHYLAXIS. */
    public record Allergy(String allergyId, String activeIngredient, String severity, String manifestation,
                          LocalDate recordedDate) {
        public static Allergy from(DrugAllergyRow row) {
            return new Allergy(row.allergyId(), row.activeIngredient(), row.severity(),
                    row.clinicalManifestation(), row.recordedDate());
        }
    }

    /**
     * A condition of the patient; {@code status} is ONGOING, PAST or TREATED. The code is empty when none was chosen,
     * and {@code chronicDisease} is what the ICD-10 catalog says of it.
     */
    public record MedicalHistoryItem(String historyId, String icd10Code, String conditionName,
                                     LocalDate diagnosisDate, String description, String status,
                                     boolean chronicDisease) {
        public static MedicalHistoryItem from(MedicalHistoryRow row) {
            return new MedicalHistoryItem(row.historyId(), row.icd10Code(), row.conditionName(),
                    row.diagnosisDate(), row.description(), row.status(), row.chronicDisease());
        }
    }
}
