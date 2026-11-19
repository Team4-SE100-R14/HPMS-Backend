package com.hpms.service.patient;

import com.hpms.dto.response.patient.PatientProfileResponse;

/**
 * What a patient sees of their own record through the portal. Read-only: nothing here changes a record.
 */
public interface PatientPortalService {

    /**
     * The profile of the patient the logged-in account belongs to.
     *
     * @param userId             the authenticated account (JWT {@code sub})
     * @param requestedPatientId the patient the client asked for, or {@code null} for the account's own; anything but
     *                           the account's own patient is refused
     * @throws com.hpms.exception.AppException {@code PAT_013} (403) when another patient is asked for,
     *         {@code PAT_014} (404) when the account is not linked to a patient
     */
    PatientProfileResponse profile(String userId, String requestedPatientId);
}
