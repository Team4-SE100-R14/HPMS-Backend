package com.hpms.dto.response.patient;

import java.time.LocalDate;

/**
 * One line of the patient's list of inpatient admissions. {@code diagnosis} is the ICD-10 diagnosis on the record,
 * {@code admissionDiagnosis} the text written when the patient was admitted and {@code dischargeConclusion} the
 * conclusion written at discharge (it also tells the condition the patient left in). Any of them is {@code null}
 * when it was not recorded; {@code dischargedAt} is {@code null} while the patient is still in treatment.
 */
public record PatientInpatientSummaryResponse(
        String inpatientId,
        String departmentName,
        LocalDate admittedAt,
        LocalDate dischargedAt,
        String status,
        String admissionDiagnosis,
        DiagnosisResponse diagnosis,
        String dischargeConclusion
) {
}
