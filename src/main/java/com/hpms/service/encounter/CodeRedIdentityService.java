package com.hpms.service.encounter;

import com.hpms.dto.request.patient.RegisterPatientRequest;
import com.hpms.dto.response.encounter.UnidentifiedCodeRedResponse;
import com.hpms.dto.response.patient.PatientSummaryResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * What happens after a Code Red visit: the front desk finds the cases whose patient is still unknown and enters the
 * real identity once it is learned.
 */
public interface CodeRedIdentityService {

    /**
     * The Code Red visits whose patient is still temporary, the oldest first. A receptionist or a nurse of the
     * emergency department may read it; every read is audited.
     *
     * @throws com.hpms.exception.AppException {@code ENC_005} for anyone else
     */
    Page<UnidentifiedCodeRedResponse> listUnidentified(QueueViewer viewer, Pageable pageable);

    /**
     * Replaces the placeholders of the temporary patient of the visit with the identity entered, which must meet the
     * same rules as a registration, and makes the patient an ordinary one. The visit keeps its place in the queue.
     *
     * @throws com.hpms.exception.AppException {@code ENC_008} when the visit is not a Code Red visit, {@code ENC_007}
     *         when the identity was entered already, {@code PAT_002} or {@code PAT_009} when the citizen ID or the
     *         insurance number belongs to another patient
     */
    PatientSummaryResponse completeIdentity(String encounterId, RegisterPatientRequest identity, String actorUserId);
}
