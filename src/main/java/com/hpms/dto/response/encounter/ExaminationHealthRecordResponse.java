package com.hpms.dto.response.encounter;

import com.hpms.repository.patient.DrugAllergyRow;
import com.hpms.repository.patient.MedicalHistoryRow;

import java.time.LocalDate;
import java.util.List;

/**
 * What the examining doctor reads of the patient's lifetime health record: the drug allergies (the most severe
 * first), the chronic diseases the patient still has, and the other conditions (the ones still going on first). All of
 * it is what doctors entered in the record. A list with nothing in it is empty. Nothing that identifies or reaches the
 * patient (citizen ID, phone numbers, insurance) is part of it.
 */
public record ExaminationHealthRecordResponse(
        String encounterId,
        String patientId,
        String healthRecordId,
        List<Allergy> allergies,
        List<ChronicCondition> chronicConditions,
        List<MedicalHistoryItem> medicalHistory
) {

    /** An allergy that still applies; {@code severity} is MILD, MODERATE, SEVERE or ANAPHYLAXIS. */
    public record Allergy(String activeIngredient, String severity, String manifestation, LocalDate recordedDate) {
        public static Allergy from(DrugAllergyRow row) {
            return new Allergy(row.activeIngredient(), row.severity(),
                    row.clinicalManifestation(), row.recordedDate());
        }
    }

    /**
     * An ongoing condition whose ICD-10 code the catalog marks as chronic. The record keeps one diagnosis date, so
     * the first and the last are the same.
     */
    public record ChronicCondition(String icd10Code, String diseaseName, LocalDate firstDiagnosedDate,
                                   LocalDate lastDiagnosedDate, String description) {
        public static ChronicCondition from(MedicalHistoryRow row) {
            return new ChronicCondition(row.icd10Code(), row.conditionName(), row.diagnosisDate(),
                    row.diagnosisDate(), row.description());
        }
    }

    /** Any other condition; {@code status} is ONGOING, PAST or TREATED, and the code is empty when none was chosen. */
    public record MedicalHistoryItem(String icd10Code, String conditionName, LocalDate diagnosisDate, String description,
                                     String status) {
        public static MedicalHistoryItem from(MedicalHistoryRow row) {
            return new MedicalHistoryItem(row.icd10Code(), row.conditionName(), row.diagnosisDate(),
                    row.description(), row.status());
        }
    }
}
