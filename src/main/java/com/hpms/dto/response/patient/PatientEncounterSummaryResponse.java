package com.hpms.dto.response.patient;

import java.time.LocalDate;

/**
 * One line of the patient's list of completed outpatient visits. The doctor, the department and the diagnosis are
 * {@code null} when the visit has none on record.
 *
 * @param status {@code COMPLETED}, or {@code AUTO_LOCKED} when the system closed the visit after 24 hours; such a visit
 *               may have no doctor, diagnosis or conclusion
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
