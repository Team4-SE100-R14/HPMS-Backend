package com.hpms.repository.patient;

import java.time.LocalDate;

/** One past or ongoing condition of a patient as the doctor of a visit reads it from the health record. */
public record MedicalHistoryRow(String conditionName, LocalDate diagnosisDate, String description, String status) {
}
