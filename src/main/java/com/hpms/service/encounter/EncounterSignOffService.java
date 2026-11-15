package com.hpms.service.encounter;

import com.hpms.dto.request.encounter.SignOffRequest;
import com.hpms.dto.response.encounter.SignedEncounterResponse;

/**
 * Sign-off of an outpatient encounter and the permanent read-only lock that follows (UC-EXAM-03).
 */
public interface EncounterSignOffService {

    /**
     * Completes the encounter and locks it, atomically, after checking that it is in progress, has symptoms,
     * an ICD-10 diagnosis and a conclusion, and has no unfinished paraclinical order or prescription draft.
     *
     * @param actorUserId account of the signing doctor, who must be the encounter's examining doctor
     */
    SignedEncounterResponse signOff(String encounterId, SignOffRequest request, String actorUserId);
}
