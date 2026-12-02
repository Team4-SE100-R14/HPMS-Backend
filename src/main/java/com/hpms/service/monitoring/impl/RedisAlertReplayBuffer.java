package com.hpms.service.monitoring.impl;

import com.hpms.constant.MonitoringConstants;
import com.hpms.constant.RedisKeys;
import com.hpms.repository.monitoring.MedicalAlertRepository;
import com.hpms.service.monitoring.AlertReplayBuffer;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations.TypedTuple;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The counter and the per-ward buffers in Redis, so they survive a restart of the application and are the same for
 * every connection. A buffer is a sorted set scored by the event id; each member is {@code epochMillis|json}, which
 * lets the age of an event be read without parsing the JSON.
 *
 * <p>When an event leaves a buffer (size or age) the highest id that left is remembered per ward. A client that asks
 * for events after an id below it may have missed some, which is how an incomplete replay is detected.
 */
@Component
public class RedisAlertReplayBuffer implements AlertReplayBuffer {

    // What is stored in Redis, with an example (ward DEP_INPATIENT, the 7th alert broadcast so far):
    //   hpms:alert-sequence                     = 7    the counter: the id of the last alert broadcast
    //   hpms:alert-buffer:DEP_INPATIENT         = a sorted set; one member "1764000000000|{...alert json...}", score 7
    //   hpms:alert-buffer-trimmed:DEP_INPATIENT = 3    the highest id that already left the buffer
    // A client that comes back with Last-Event-ID = 5 asks for the scores above 5. If that id is below the trimmed
    // value, some events may be missing, and the caller tells the client to read the unacknowledged alerts instead.
    private static final char SEPARATOR = '|';

    /** Raises the "highest id that left the buffer" mark of a ward, never lowers it (KEYS[1] mark, ARGV[1] id, ARGV[2] ttl ms). */
    private static final RedisScript<Long> RAISE_TRIMMED = new DefaultRedisScript<>("""
            local current = redis.call('GET', KEYS[1])
            if not current or tonumber(current) < tonumber(ARGV[1]) then
                redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2])
                return 1
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final MedicalAlertRepository alertRepository;

    public RedisAlertReplayBuffer(StringRedisTemplate redis, MedicalAlertRepository alertRepository) {
        this.redis = redis;
        this.alertRepository = alertRepository;
    }

    @Override
    public long nextSequence() {
        if (!Boolean.TRUE.equals(redis.hasKey(RedisKeys.ALERT_SEQUENCE))) {
            // Redis lost its data: carry on after the highest number ever handed out, never from 1 again
            Long highest = alertRepository.maxEventSequence();
            redis.opsForValue().setIfAbsent(RedisKeys.ALERT_SEQUENCE, String.valueOf(highest == null ? 0 : highest));
        }
        Long next = redis.opsForValue().increment(RedisKeys.ALERT_SEQUENCE);
        if (next == null) {
            throw new IllegalStateException("Redis did not return the next alert sequence");
        }
        return next;
    }

    @Override
    public void append(String ward, long sequence, String json, Instant now) {
        String key = RedisKeys.ALERT_BUFFER + ward;
        redis.opsForZSet().add(key, now.toEpochMilli() + String.valueOf(SEPARATOR) + json, sequence);
        trimBySize(ward, key);
        trimByAge(ward, key, now);
        redis.expire(key, MonitoringConstants.BUFFER_IDLE_TTL);
    }

    @Override
    public Replay replay(Collection<String> wards, long lastEventId, Instant now) {
        boolean complete = isCovered(wards, lastEventId, now);
        long cutoff = now.minus(MonitoringConstants.REPLAY_MAX_AGE).toEpochMilli();
        List<BufferedEvent> events = new ArrayList<>();
        for (String ward : wards) {
            Set<TypedTuple<String>> found = redis.opsForZSet().rangeByScoreWithScores(
                    RedisKeys.ALERT_BUFFER + ward, lastEventId + 1, Double.POSITIVE_INFINITY);
            if (found == null) {
                continue;
            }
            for (TypedTuple<String> tuple : found) {
                String member = tuple.getValue();
                if (member == null || tuple.getScore() == null || epochMillisOf(member) < cutoff) {
                    continue;
                }
                events.add(new BufferedEvent(ward, tuple.getScore().longValue(), jsonOf(member)));
            }
        }
        events.sort(Comparator.comparingLong(BufferedEvent::sequence));
        return new Replay(events, complete);
    }

    private boolean isCovered(Collection<String> wards, long lastEventId, Instant now) {
        String counter = redis.opsForValue().get(RedisKeys.ALERT_SEQUENCE);
        if (counter == null || lastEventId > Long.parseLong(counter)) {
            return false;
        }
        for (String ward : wards) {
            String trimmed = redis.opsForValue().get(RedisKeys.ALERT_BUFFER_TRIMMED + ward);
            if (trimmed != null && lastEventId < Long.parseLong(trimmed)) {
                return false;
            }
        }
        // the client's last alert must be inside the window, or alerts between it and the buffer may be gone
        return alertRepository.findDetectedTimeByEventSequence(lastEventId)
                .map(detected -> !detected.isBefore(now.minus(MonitoringConstants.REPLAY_MAX_AGE)))
                .orElse(false);
    }

    private void trimBySize(String ward, String key) {
        Long size = redis.opsForZSet().size(key);
        if (size == null || size <= MonitoringConstants.REPLAY_MAX_EVENTS) {
            return;
        }
        Set<TypedTuple<String>> oldest = redis.opsForZSet().rangeWithScores(key, 0,
                size - MonitoringConstants.REPLAY_MAX_EVENTS - 1);
        drop(ward, key, oldest);
    }

    private void trimByAge(String ward, String key, Instant now) {
        long cutoff = now.minus(MonitoringConstants.REPLAY_MAX_AGE).toEpochMilli();
        // One read of the oldest events (a buffer holds at most REPLAY_MAX_EVENTS + 1 here), then one removal:
        // the events are in id order, which is also time order, so the expired ones are a prefix.
        Set<TypedTuple<String>> oldest = redis.opsForZSet().rangeWithScores(key, 0, MonitoringConstants.REPLAY_MAX_EVENTS);
        if (oldest == null || oldest.isEmpty()) {
            return;
        }
        Set<TypedTuple<String>> expired = new LinkedHashSet<>();
        for (TypedTuple<String> tuple : oldest) {
            if (tuple.getValue() == null || epochMillisOf(tuple.getValue()) >= cutoff) {
                break;
            }
            expired.add(tuple);
        }
        drop(ward, key, expired);
    }

    private void drop(String ward, String key, Set<TypedTuple<String>> tuples) {
        if (tuples == null || tuples.isEmpty()) {
            return;
        }
        double highest = 0;
        for (TypedTuple<String> tuple : tuples) {
            if (tuple.getScore() != null) {
                highest = Math.max(highest, tuple.getScore());
            }
        }
        redis.opsForZSet().remove(key, tuples.stream().map(TypedTuple::getValue).toArray());
        // the watermark only ever goes up, even when two appends trim the same ward at once
        redis.execute(RAISE_TRIMMED, List.of(RedisKeys.ALERT_BUFFER_TRIMMED + ward), String.valueOf((long) highest),
                String.valueOf(MonitoringConstants.BUFFER_IDLE_TTL.toMillis()));
    }

    private static long epochMillisOf(String member) {
        return Long.parseLong(member.substring(0, member.indexOf(SEPARATOR)));
    }

    private static String jsonOf(String member) {
        return member.substring(member.indexOf(SEPARATOR) + 1);
    }
}
