package com.hpms.repository.inpatient;

import java.time.Instant;

/**
 * One inpatient record waiting for a bed, read with the patient, the department and the doctor in charge in a single
 * query. {@code icd10Code} is empty for a record created before the code was required.
 */
public record InpatientQueueRow(
        String inpatientId,
        String patientId,
        String patientFullName,
        String departmentCode,
        String departmentName,
        String admissionDiagnosis,
        String icd10Code,
        String attendingDoctorId,
        String attendingDoctorName,
        Instant indicatedAt) {
}
