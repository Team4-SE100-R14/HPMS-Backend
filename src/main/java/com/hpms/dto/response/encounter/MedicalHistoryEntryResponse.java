package com.hpms.dto.response.encounter;

import com.hpms.entity.patient.MedicalHistory;

import java.time.LocalDate;

/**
 * A condition that was just recorded or changed. {@code chronicDisease} is what the ICD-10 catalog says of its code, and is
 * always {@code false} for a condition without a code.
 */
public record MedicalHistoryEntryResponse(String historyId, String icd10Code, String conditionName,
                                             LocalDate diagnosisDate, String description, String status,
                                             boolean chronicDisease) {

    public static MedicalHistoryEntryResponse from(MedicalHistory history, boolean chronicDisease) {
        return new MedicalHistoryEntryResponse(history.getHistoryId(), history.getIcd10Code(),
                history.getConditionName(), history.getDiagnosisDate(), history.getDescription(),
                history.getStatus(), chronicDisease);
    }
}
