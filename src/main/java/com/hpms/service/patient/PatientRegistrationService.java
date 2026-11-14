package com.hpms.service.patient;

import com.hpms.dto.request.patient.RegisterPatientRequest;
import com.hpms.dto.response.patient.PatientRegisteredResponse;

/**
 * Registration of a new patient and their lifetime health record at the front desk (UC-ADM-02).
 */
public interface PatientRegistrationService {

    /**
     * Creates the patient ({@code BN-YY-xxxx}) and the one health record ({@code HSSK-YY-xxxx}) in a single
     * transaction. A citizen ID or health insurance number that already belongs to a patient is refused; a shared
     * phone number is allowed and reported in the response.
     */
    PatientRegisteredResponse register(RegisterPatientRequest request, String actorUserId);
}
