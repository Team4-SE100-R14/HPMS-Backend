package com.hpms.service.encounter;

import com.hpms.dto.request.encounter.AddendumRequest;
import com.hpms.dto.response.encounter.AddendumResponse;

import java.util.List;

/**
 * Append-only addenda on a locked encounter (UC-EXAM-04).
 */
public interface EncounterAddendumService {

    /**
     * Adds an addendum to a completed, locked encounter; the encounter itself is never changed. The call is
     * idempotent on {@code idempotencyKey}: sending the same request again returns the addendum the first one
     * created instead of adding a second. The same key with different content is refused.
     */
    AddendumOutcome add(String encounterId, AddendumRequest request, String idempotencyKey, String actorUserId);

    /** The addenda of the encounter, oldest first. */
    List<AddendumResponse> list(String encounterId, String actorUserId);
}
