package com.hpms.dto.response.monitoring;

import java.time.Instant;

/** One row of the ward worklist a nurse picks an admitted patient from. */
public record AdmittedPatientResponse(
        String inpatientId,
        String patientCode,
        String patientFullName,
        String departmentCode,
        String roomNumber,
        String bedId,
        Instant admittedAt) {
}
