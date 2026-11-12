package com.hpms.service.patient;

import com.hpms.dto.response.patient.UnmaskResponse;
import com.hpms.enums.PiiField;

/**
 * Controlled access to the plaintext of masked patient identity data.
 */
public interface PatientPiiService {

    /**
     * Reveals one attribute of one patient to a user who is allowed to see it, and records the
     * attempt, successful or not, in the audit trail.
     *
     * @param actorUserId the authenticated user (JWT {@code sub})
     * @param actorRole   the role of the user (JWT {@code role})
     * @param patientId   the patient whose data is requested
     * @param attribute   which attribute to reveal; must be one that is shown masked
     */
    UnmaskResponse unmask(String actorUserId, String actorRole, String patientId, PiiField attribute);
}
