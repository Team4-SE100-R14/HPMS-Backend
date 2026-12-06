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

    private final StringRedisTemplate redisTemplate;

    public RedisAiReportCooldownStore(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public boolean acquire(String reportMonth, Duration cooldownDuration) {
        String cooldownKey = RedisKeys.AI_REPORT_COOLDOWN + reportMonth;
        return Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(cooldownKey, "1", cooldownDuration));
    }
}
