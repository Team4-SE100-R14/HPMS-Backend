package com.hpms.dto.response.monitoring;

import java.time.Instant;
import java.util.List;

/** One row of the ward worklist a nurse picks an admitted patient from, including the latest evaluated vitals. */
public record AdmittedPatientResponse(
        String inpatientId,
        String patientCode,
        String patientFullName,
        String departmentCode,
        String roomNumber,
        String bedId,
        Instant admittedAt,
        Instant latestMeasuredAt,
        List<AlertEvent.Parameter> latestReadings) {

    public AdmittedPatientResponse(String inpatientId, String patientCode, String patientFullName,
                                   String departmentCode, String roomNumber, String bedId, Instant admittedAt) {
        this(inpatientId, patientCode, patientFullName, departmentCode, roomNumber, bedId, admittedAt, null, List.of());
    }
}
