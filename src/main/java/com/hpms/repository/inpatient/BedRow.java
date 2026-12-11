package com.hpms.repository.inpatient;

import java.time.Instant;

/**
 * One bed with the patient lying in it, read in a single query. Everything about the patient is null for a bed with
 * nobody in it.
 */
public record BedRow(
        String bedId,
        String roomNumber,
        String departmentCode,
        String departmentName,
        String bedStatus,
        String inpatientId,
        String patientId,
        String patientFullName,
        String attendingDoctorId,
        String attendingDoctorName,
        String admissionDiagnosis,
        Instant admittedAt,
        Instant occupiedSince) {
}
