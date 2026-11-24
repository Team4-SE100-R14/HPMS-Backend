package com.hpms.dto.response.patient;

import java.time.LocalDate;

/**
 * One line of the patient's list of completed outpatient visits. The doctor, the department and the diagnosis are
 * {@code null} when the visit has none on record.
 */
public record PatientEncounterSummaryResponse(
        String encounterId,
        LocalDate examDate,
        String status,
        String doctorName,
        String departmentName,
        DiagnosisResponse diagnosis
) {
}
