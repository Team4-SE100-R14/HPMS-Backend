package com.hpms.service.patient.cache;

import com.hpms.dto.response.patient.PatientDetailResponse;

import java.util.Optional;

/**
 * Cache-aside store for {@link PatientDetailResponse}: the caller looks here first, reads the database on a miss and
 * then {@link #put puts} the result. It only ever holds display-masked data.
 *
 * <p>A cache is an optimisation, never a source of truth, so no method may throw: a store that cannot be reached
 * answers {@link #get} with "not cached" and ignores {@link #put} and {@link #evict}.
 */
public interface PatientDetailCache {

    Optional<PatientDetailResponse> get(String patientId);

    /** Keeps the detail for {@code PatientConstants.DETAIL_CACHE_TTL}. */
    void put(PatientDetailResponse detail);

    /** Forgets a patient; whatever changes a patient's data must call this. */
    void evict(String patientId);
}
