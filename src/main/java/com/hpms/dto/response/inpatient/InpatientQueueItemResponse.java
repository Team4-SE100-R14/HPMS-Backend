package com.hpms.dto.response.inpatient;

import com.hpms.dto.response.inpatient.AdmissionResponse.DoctorSummary;

import java.time.Instant;

/**
 * One patient admitted and waiting for a bed. It holds what the nurse needs to choose a bed and nothing more: no
 * citizen ID, phone number or address.
 *
 * @param inpatientId      the code of the inpatient record, {@code BA-YY-xxxx}
 * @param patientId        the patient, {@code BN-YY-xxxx}
 * @param departmentCode   the department that will treat the patient, where a bed is needed
 * @param indicatedAt      when the admission was ordered
 * @param waitingMinutes   how long the patient has waited since then, in whole minutes
 */
public record InpatientQueueItemResponse(
        String inpatientId,
        String patientId,
        String patientFullName,
        String departmentCode,
        String departmentName,
        String admissionDiagnosis,
        String icd10Code,
        DoctorSummary attendingDoctor,
        Instant indicatedAt,
        long waitingMinutes
) {
}
