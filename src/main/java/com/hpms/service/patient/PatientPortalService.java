package com.hpms.service.patient;

import com.hpms.dto.response.patient.OwnUnmaskResponse;
import com.hpms.dto.response.patient.PatientProfileResponse;
import com.hpms.enums.PiiField;

import java.util.List;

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

    /**
     * The full value of masked attributes of the patient's own profile. The patient owns the data, so the values are
     * not hidden again after a time and the access is audited as an ordinary read, not as the strict "unmask" the
     * staff are held to.
     *
     * @param attributes what to reveal; each must be one the profile shows masked
     * @throws com.hpms.exception.AppException {@code SYS_006} for an attribute that is not masked, {@code PAT_013}
     *         when another patient is asked for, {@code PAT_014} when the account is not linked to a patient,
     *         {@code PAT_008} when a stored value cannot be decrypted
     */
    OwnUnmaskResponse unmask(String userId, String requestedPatientId, List<PiiField> attributes);
}
