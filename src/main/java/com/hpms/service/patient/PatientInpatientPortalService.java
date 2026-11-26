package com.hpms.service.patient;

import com.hpms.dto.response.patient.PatientInpatientSummaryResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * The inpatient admissions a patient sees of their own record through the portal. Read-only: nothing here changes a
 * record. Only admissions that ended with a discharge are shown.
 */
public interface PatientInpatientPortalService {

    /**
     * The discharged admissions of the patient the logged-in account belongs to, the most recent first.
     *
     * @param userId             the authenticated account (JWT {@code sub})
     * @param requestedPatientId the patient the client asked for, or {@code null} for the account's own
     * @throws com.hpms.exception.AppException {@code PAT_013} (403) when another patient is asked for,
     *         {@code PAT_014} (404) when the account is not linked to a patient
     */
    Page<PatientInpatientSummaryResponse> listDischargedAdmissions(String userId, String requestedPatientId,
            Pageable pageable);
}
