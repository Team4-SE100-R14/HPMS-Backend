package com.hpms.service.monitoring;

import com.hpms.dto.request.monitoring.RecordVitalsRequest;
import com.hpms.dto.response.monitoring.AdmittedPatientResponse;
import com.hpms.dto.response.monitoring.InpatientVitalsContextResponse;
import com.hpms.dto.response.monitoring.VitalSignsResponse;

import java.util.Collection;
import java.util.List;

/** Bedside vital sign charting for admitted patients (UC-REC-05.1.a to 05.1.c). */
public interface VitalSignsService {

    /** UC-REC-05.1.a worklist: patients under treatment in the given wards. */
    List<AdmittedPatientResponse> admittedPatients(Collection<String> departmentCodes);

    /** UC-REC-05.1.a: the form context of one admitted patient; refused when the record is not under treatment. */
    InpatientVitalsContextResponse context(String inpatientId);

    /** UC-REC-05.1.b and 05.1.c: stores a sheet (complete or not) and hands it to the rule engine. */
    VitalSignsResponse record(RecordVitalsRequest request, String actorUserId);
}
