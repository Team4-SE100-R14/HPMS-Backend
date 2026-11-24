package com.hpms.service.encounter;

import com.hpms.dto.request.encounter.CreateEncounterRequest;
import com.hpms.dto.response.encounter.EncounterQueuedResponse;

/**
 * Reception of a visit at the front desk (UC-ADM-03).
 */
public interface EncounterIntakeService {

    /**
     * Registers the visit and puts the patient in the queue of the department that follows from the classification
     * (emergency: priority 1, emergency department; otherwise priority 2, outpatient department), with the next number
     * of that department's day. The visit, its number and its audit entry are saved in one transaction, so the queue
     * lives in the database and survives a restart.
     *
     * <p>The screens of the department are told after the commit. If that fails the visit stays and the response says
     * so ({@code notifyFailed}).
     *
     * @throws com.hpms.exception.AppException {@code PAT_001} unknown patient; {@code ENC_001} the patient already has a
     *         visit that is not finished; {@code ENC_002} no health record; {@code ENC_003} the department is not
     *         available; {@code ENC_004} the database stayed busy after several attempts
     */
    EncounterQueuedResponse receiveIntoQueue(CreateEncounterRequest request, String actorUserId);
}
