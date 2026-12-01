package com.hpms.dto.response.encounter;

import com.hpms.constant.AccountConstants;
import com.hpms.repository.consultation.ChronicConditionRow;
import com.hpms.repository.patient.DrugAllergyRow;
import com.hpms.repository.patient.MedicalHistoryRow;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * What the examining doctor reads of the patient's lifetime health record: the drug allergies (the most severe
 * first), the chronic diseases diagnosed in earlier signed visits, and the conditions entered in the record (the ones
 * still going on first). Read only. A list with nothing in it is empty. Nothing that identifies or reaches the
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

    /** A chronic disease from the final diagnosis of a signed visit, with when it was first and last diagnosed. */
    public record ChronicCondition(String icd10Code, String diseaseName, LocalDate firstDiagnosedDate,
                                   LocalDate lastDiagnosedDate) {
        public static ChronicCondition from(ChronicConditionRow row) {
            return new ChronicCondition(row.icd10Code(), row.diseaseName(),
                    dateOf(row.firstDiagnosedAt()), dateOf(row.lastDiagnosedAt()));
        }

        private static LocalDate dateOf(Instant instant) {
            return instant.atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
        }
    }

    /** A condition entered in the record; {@code status} is ONGOING, PAST or TREATED. */
    public record MedicalHistoryItem(String conditionName, LocalDate diagnosisDate, String description,
                                     String status) {
        public static MedicalHistoryItem from(MedicalHistoryRow row) {
            return new MedicalHistoryItem(row.conditionName(), row.diagnosisDate(),
                    row.description(), row.status());
        }
    }
}
