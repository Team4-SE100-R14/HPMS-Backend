package com.hpms.repository.patient;

import com.hpms.enums.MedicalHistoryStatus;

import java.time.LocalDate;

/**
 * One past or ongoing condition of a patient's health record. {@code icd10Code} is empty for a condition that was
 * entered without a code, and {@code chronicDisease} is what the ICD-10 catalog says of the code.
 */
public record MedicalHistoryRow(String icd10Code, String conditionName, LocalDate diagnosisDate, String description,
                                String status, boolean chronicDisease) {

    /** Whether the condition is a chronic disease the patient still has: the rule every screen shares. */
    public boolean isOngoingChronicDisease() {
        return chronicDisease && MedicalHistoryStatus.ONGOING.is(status);
    }
}
