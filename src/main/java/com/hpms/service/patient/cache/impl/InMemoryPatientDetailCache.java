package com.hpms.service.patient.cache.impl;

import com.hpms.constant.PatientConstants;
import com.hpms.constant.PropertyKeys;
import com.hpms.dto.response.patient.PatientDetailResponse;
import com.hpms.service.patient.cache.PatientDetailCache;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Single-node {@link PatientDetailCache}, selected with {@code app.cache.patient-detail-store=memory}. Entries
 * expire after the same time as in Redis and are lost on restart; with several nodes each would keep its own copy.
 */
@Component
@ConditionalOnProperty(name = PropertyKeys.PATIENT_DETAIL_CACHE_STORE, havingValue = PropertyKeys.STORE_MEMORY)
public class InMemoryPatientDetailCache implements PatientDetailCache {

    private static final int PURGE_THRESHOLD = 10_000;

    private record Entry(PatientDetailResponse detail, Instant expiresAt) {
    }

    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();
    private final Clock clock;

    public InMemoryPatientDetailCache(Clock clock) {
        this.clock = clock;
    }

    @Override
    public Optional<PatientDetailResponse> get(String patientId) {
        Entry entry = entries.get(patientId);
        if (entry == null) {
            return Optional.empty();
        }
        if (!clock.instant().isBefore(entry.expiresAt())) {
            entries.remove(patientId, entry);
            return Optional.empty();
        }
        return Optional.of(entry.detail());
    }

    @Override
    public void put(PatientDetailResponse detail) {
        Instant now = clock.instant();
        if (entries.size() > PURGE_THRESHOLD) {
            entries.values().removeIf(entry -> !now.isBefore(entry.expiresAt()));
        }
        entries.put(detail.patientId(), new Entry(detail, now.plus(PatientConstants.DETAIL_CACHE_TTL)));
    }

    @Override
    public void evict(String patientId) {
        entries.remove(patientId);
    }
}
