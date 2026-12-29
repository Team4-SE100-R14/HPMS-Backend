package com.hpms.dto.response.monitoring;

import java.time.Instant;
import java.util.List;

/**
 * What the bedside form needs for one admitted patient (UC-REC-05.1.a): who and where the patient is, the range
 * each value must lie in, and the last valid sheet.
 */
public record InpatientVitalsContextResponse(
        String inpatientId,
        String patientCode,
        String patientFullName,
        String departmentCode,
        String roomNumber,
        String bedId,
        Instant admittedAt,
        List<ParameterLimit> limits,
        VitalSignsResponse latestVitals,
        List<AlertEvent.Parameter> latestReadings) {

    public InpatientVitalsContextResponse(String inpatientId, String patientCode, String patientFullName,
                                          String departmentCode, String roomNumber, String bedId, Instant admittedAt,
                                          List<ParameterLimit> limits, VitalSignsResponse latestVitals) {
        this(inpatientId, patientCode, patientFullName, departmentCode, roomNumber, bedId, admittedAt, limits,
                latestVitals, List.of());
    }

    /** Inclusive physiological range of one value, for the client-side validator. */
    public record ParameterLimit(String parameter, String unit, String min, String max) {
    }
}
