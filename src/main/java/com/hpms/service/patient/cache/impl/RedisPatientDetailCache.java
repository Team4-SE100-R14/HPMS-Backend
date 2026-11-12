package com.hpms.service.patient.cache.impl;

import com.hpms.constant.PatientConstants;
import com.hpms.constant.PropertyKeys;
import com.hpms.constant.RedisKeys;
import com.hpms.dto.response.patient.PatientDetailResponse;
import com.hpms.service.patient.cache.PatientDetailCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * {@link PatientDetailCache} shared by every node through Redis: one JSON string per patient that expires by itself.
 * Redis failures are logged (at most once per interval) and treated as a cache miss, so an outage slows the lookup
 * down but never breaks it.
 */
@Component
@ConditionalOnProperty(name = PropertyKeys.PATIENT_DETAIL_CACHE_STORE, havingValue = PropertyKeys.STORE_REDIS,
        matchIfMissing = true)
public class RedisPatientDetailCache implements PatientDetailCache {

    private static final Logger log = LoggerFactory.getLogger(RedisPatientDetailCache.class);
    private static final Duration LOG_INTERVAL = Duration.ofSeconds(30);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final AtomicLong lastErrorLoggedAtMillis = new AtomicLong();

    public RedisPatientDetailCache(StringRedisTemplate redis, ObjectMapper objectMapper, Clock clock) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    public Optional<PatientDetailResponse> get(String patientId) {
        String key = key(patientId);
        try {
            String json = redis.opsForValue().get(key);
            if (json == null) {
                return Optional.empty();
            }
            try {
                return Optional.of(objectMapper.readValue(json, PatientDetailResponse.class));
            } catch (RuntimeException unreadable) {
                // An entry written by another version of the application: drop it and read the database
                redis.delete(key);
                return Optional.empty();
            }
        } catch (RuntimeException e) {
            logUnavailable("read", e);
            return Optional.empty();
        }
    }

    @Override
    public void put(PatientDetailResponse detail) {
        try {
            redis.opsForValue().set(key(detail.patientId()), objectMapper.writeValueAsString(detail),
                    PatientConstants.DETAIL_CACHE_TTL);
        } catch (RuntimeException e) {
            logUnavailable("write", e);
        }
    }

    @Override
    public void evict(String patientId) {
        try {
            redis.delete(key(patientId));
        } catch (RuntimeException e) {
            logUnavailable("evict", e);
        }
    }

    private static String key(String patientId) {
        return RedisKeys.PATIENT_DETAIL + patientId;
    }

    /** Logs at most once per interval, so an outage does not write a line for every request. */
    private void logUnavailable(String operation, RuntimeException e) {
        long now = clock.millis();
        long last = lastErrorLoggedAtMillis.get();
        if (now - last >= LOG_INTERVAL.toMillis() && lastErrorLoggedAtMillis.compareAndSet(last, now)) {
            log.error("Patient detail cache unavailable during {}; reading the database instead: {}",
                    operation, e.toString());
        }
    }
}
