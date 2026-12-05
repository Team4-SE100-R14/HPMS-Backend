package com.hpms.service.analytics.impl;

import com.hpms.constant.RedisKeys;
import com.hpms.service.analytics.AiReportCooldownStore;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * The cooldown as a Redis key that expires by itself. {@code SET NX EX} is atomic, so two simultaneous manual
 * triggers of the same month cannot both start the workflow.
 */
@Component
public class RedisAiReportCooldownStore implements AiReportCooldownStore {

    private final StringRedisTemplate redis;

    public RedisAiReportCooldownStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public boolean acquire(String reportMonth, Duration window) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(RedisKeys.AI_REPORT_COOLDOWN + reportMonth, "1",
                window));
    }
}
