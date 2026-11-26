package com.hpms.service.patient;

import com.hpms.dto.response.patient.PatientMedicationResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * The medicines a patient is taking now, as the portal shows them. Read-only: nothing here changes a prescription.
 */
public interface PatientMedicationPortalService {

    /**
     * The medicines of the patient the logged-in account belongs to whose course has not ended: lines of the
     * prescriptions that stand (issued and not replaced) from completed visits, from the prescription's day through
     * its last day, by the hospital's calendar. The most recently prescribed first.
     *
     * @param userId             the authenticated account (JWT {@code sub})
     * @param requestedPatientId the patient the client asked for, or {@code null} for the account's own
     * @throws com.hpms.exception.AppException {@code PAT_013} (403) when another patient is asked for,
     *         {@code PAT_014} (404) when the account is not linked to a patient
     */
    Page<PatientMedicationResponse> listCurrent(String userId, String requestedPatientId, Pageable pageable);
}
