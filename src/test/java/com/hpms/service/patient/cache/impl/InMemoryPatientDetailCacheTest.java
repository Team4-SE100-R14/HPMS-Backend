package com.hpms.service.patient.cache.impl;

import com.hpms.constant.PatientConstants;
import com.hpms.dto.response.patient.PatientDetailResponse;
import com.hpms.support.MutableClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryPatientDetailCacheTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-12T03:00:00Z"));
    private final InMemoryPatientDetailCache cache = new InMemoryPatientDetailCache(clock);

    private static PatientDetailResponse detail(String id) {
        return new PatientDetailResponse(id, "HSSK-26-0001", "Nguyễn Văn A", LocalDate.of(1990, 5, 17), "MALE",
                "079xxxxxx123", "090xxxx567", "Lê Thị B", "091xxxx999", LocalDate.of(2026, 11, 12));
    }

    @Test
    @DisplayName("A stored detail should be returned until the cache time is over")
    void expires() {
        cache.put(detail("BN-26-0001"));

        assertThat(cache.get("BN-26-0001")).contains(detail("BN-26-0001"));
        clock.advance(PatientConstants.DETAIL_CACHE_TTL.minusSeconds(1));
        assertThat(cache.get("BN-26-0001")).isPresent();
        clock.advance(Duration.ofSeconds(1));
        assertThat(cache.get("BN-26-0001")).isEmpty();
    }

    @Test
    @DisplayName("An unknown patient should be a miss, and evict should forget one")
    void missAndEvict() {
        assertThat(cache.get("BN-26-9999")).isEmpty();

        cache.put(detail("BN-26-0002"));
        cache.evict("BN-26-0002");

        assertThat(cache.get("BN-26-0002")).isEmpty();
    }
}
