package com.hpms.service.patient.cache.impl;

import com.hpms.constant.PatientConstants;
import com.hpms.dto.response.patient.PatientDetailResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RedisPatientDetailCacheTest {

    private static final PatientDetailResponse DETAIL = new PatientDetailResponse("BN-26-0001", "HSSK-26-0001",
            "Nguyễn Văn A", false, LocalDate.of(1990, 5, 17), "MALE", "079xxxxxx123", "090xxxx567", "Lê Thị B",
            "091xxxx999", LocalDate.of(2026, 11, 12));

    @Mock private StringRedisTemplate redis;
    @Mock private ValueOperations<String, String> values;

    private RedisPatientDetailCache cache;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(values);
        cache = new RedisPatientDetailCache(redis, JsonMapper.builder().build(), Clock.systemUTC());
    }

    @Test
    @DisplayName("A detail should be stored as JSON under the patient key with the cache time")
    void storesWithTimeToLive() {
        cache.put(DETAIL);

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(values).set(eq("hpms:patient-detail:BN-26-0001"), json.capture(),
                eq(PatientConstants.DETAIL_CACHE_TTL));
        assertThat(json.getValue()).contains("\"patientId\":\"BN-26-0001\"").contains("079xxxxxx123")
                .doesNotContain("address");
    }

    @Test
    @DisplayName("What was stored should be read back unchanged")
    void roundTrips() {
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        cache.put(DETAIL);
        verify(values).set(anyString(), json.capture(), any(Duration.class));
        when(values.get("hpms:patient-detail:BN-26-0001")).thenReturn(json.getValue());

        assertThat(cache.get("BN-26-0001")).contains(DETAIL);
    }

    @Test
    @DisplayName("An unreadable entry should be dropped and treated as a miss")
    void dropsUnreadableEntry() {
        when(values.get("hpms:patient-detail:BN-26-0001")).thenReturn("{not json");

        assertThat(cache.get("BN-26-0001")).isEmpty();
        verify(redis).delete("hpms:patient-detail:BN-26-0001");
    }

    @Test
    @DisplayName("Redis being down should look like an empty cache and never throw")
    void failsOpen() {
        when(values.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        doThrow(new RedisConnectionFailureException("down")).when(values).set(anyString(), anyString(), any(Duration.class));
        when(redis.delete(anyString())).thenThrow(new RedisConnectionFailureException("down"));

        assertThat(cache.get("BN-26-0001")).isEmpty();
        assertThatNoException().isThrownBy(() -> cache.put(DETAIL));
        assertThatNoException().isThrownBy(() -> cache.evict("BN-26-0001"));
    }
}
