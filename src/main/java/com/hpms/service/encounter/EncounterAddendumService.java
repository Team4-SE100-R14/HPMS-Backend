package com.hpms.service.encounter;

import com.hpms.dto.request.encounter.AddendumRequest;
import com.hpms.dto.response.encounter.AddendumResponse;

import java.util.List;

/**
 * Append-only addenda on a locked encounter (UC-EXAM-04).
 */
public interface EncounterAddendumService {

    /** Adds an addendum to a completed, locked encounter; the encounter itself is never changed. */
    AddendumResponse add(String encounterId, AddendumRequest request, String actorUserId);

    /** The addenda of the encounter, oldest first. */
    List<AddendumResponse> list(String encounterId, String actorUserId);
}
