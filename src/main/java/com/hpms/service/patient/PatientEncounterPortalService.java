package com.hpms.service.patient;

import com.hpms.dto.response.patient.PatientEncounterDetailResponse;
import com.hpms.dto.response.patient.PatientEncounterSummaryResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * The completed outpatient visits a patient sees of their own record through the portal. Read-only: nothing here
 * changes a record. Only completed (signed and locked) visits are shown.
 */
public interface PatientEncounterPortalService {

    /**
     * The completed visits of the patient the logged-in account belongs to, the most recent first.
     *
     * @param userId             the authenticated account (JWT {@code sub})
     * @param requestedPatientId the patient the client asked for, or {@code null} for the account's own
     * @throws com.hpms.exception.AppException {@code PAT_013} (403) when another patient is asked for,
     *         {@code PAT_014} (404) when the account is not linked to a patient
     */
    Page<PatientEncounterSummaryResponse> listCompletedEncounters(String userId, String requestedPatientId,
            Pageable pageable);

    /**
     * One completed visit of the patient: the doctor, the diagnosis, the conclusion and the doctor's instructions,
     * the prescriptions that stand and the paraclinical results.
     *
     * @throws com.hpms.exception.AppException {@code PAT_015} (404) when the visit does not exist, is not completed
     *         or is not the patient's (one answer for all three, so a patient cannot probe for other visits);
     *         {@code PAT_013} and {@code PAT_014} as for {@link #listCompletedEncounters}
     */
    PatientEncounterDetailResponse getCompletedEncounter(String userId, String requestedPatientId, String encounterId);
}
