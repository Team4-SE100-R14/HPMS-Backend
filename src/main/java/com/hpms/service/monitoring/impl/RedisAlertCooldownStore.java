package com.hpms.service.monitoring.impl;

import com.hpms.constant.RedisKeys;
import com.hpms.enums.VitalLevel;
import com.hpms.enums.VitalParameter;
import com.hpms.service.monitoring.AlertCooldownStore;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * Cooldowns as Redis keys that expire by themselves, so every node sees the same state and nothing has to be swept.
 * The key is created with its expiry in one atomic {@code SET NX EX}, which is what makes the first of two
 * simultaneous evaluations the only one that alerts.
 */
@Component
public class RedisAlertCooldownStore implements AlertCooldownStore {

    private final StringRedisTemplate redis;

    public RedisAlertCooldownStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public boolean acquire(String inpatientId, VitalParameter parameter, VitalLevel level, Duration window) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key(inpatientId, parameter, level), "1", window));
    }

    @Override
    public boolean isActive(String inpatientId, VitalParameter parameter, VitalLevel level) {
        return Boolean.TRUE.equals(redis.hasKey(key(inpatientId, parameter, level)));
    }

    @Override
    public void release(String inpatientId, VitalParameter parameter, VitalLevel level) {
        redis.delete(key(inpatientId, parameter, level));
    }

    @Override
    public void clear(String inpatientId, VitalParameter parameter) {
        redis.delete(List.of(key(inpatientId, parameter, VitalLevel.YELLOW), key(inpatientId, parameter, VitalLevel.RED)));
    }

    private static String key(String inpatientId, VitalParameter parameter, VitalLevel level) {
        return RedisKeys.ALERT_COOLDOWN + inpatientId + ":" + parameter.name() + ":" + level.name();
    }
}
