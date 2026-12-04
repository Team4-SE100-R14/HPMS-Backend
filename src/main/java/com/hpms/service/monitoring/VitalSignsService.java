package com.hpms.service.monitoring;

import com.hpms.dto.request.monitoring.RecordVitalsRequest;
import com.hpms.dto.response.monitoring.AdmittedPatientResponse;
import com.hpms.dto.response.monitoring.InpatientVitalsContextResponse;
import com.hpms.dto.response.monitoring.VitalSignsResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Collection;
import java.util.List;

/**
 * Bedside vital sign charting for admitted patients (UC-REC-05.1.a to 05.1.c). Every call that names a patient takes the
 * wards of the caller and answers "not found" for a patient of another ward.
 */
public interface VitalSignsService {

    /** UC-REC-05.1.a worklist: patients under treatment in the given wards. */
    List<AdmittedPatientResponse> admittedPatients(Collection<String> departmentCodes);

    /** UC-REC-05.1.a: the form context of one admitted patient; refused when the record is not under treatment. */
    InpatientVitalsContextResponse context(String inpatientId, Collection<String> wards);

    /** UC-REC-05.1.b and 05.1.c: stores a sheet (complete or not) and hands it to the rule engine. */
    VitalSignsResponse record(RecordVitalsRequest request, String actorUserId, Collection<String> wards);

    /**
     * The sheets of a patient, newest first, also after discharge. Voided sheets are left out unless asked for, and then
     * show as voided. This is where a nurse finds the sheet to void.
     */
    Page<VitalSignsResponse> history(String inpatientId, boolean includeVoided, Pageable pageable,
                                     Collection<String> wards);
}
