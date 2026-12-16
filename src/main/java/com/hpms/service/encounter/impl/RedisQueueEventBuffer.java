package com.hpms.service.encounter.impl;

import com.hpms.constant.EncounterConstants;
import com.hpms.constant.RedisKeys;
import com.hpms.dto.response.encounter.EncounterAutoLockedEvent;
import com.hpms.dto.response.encounter.EncounterCalledEvent;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.service.encounter.QueueEventBuffer;
import com.hpms.service.encounter.QueueStreamEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * {@link QueueEventBuffer} kept in Redis, so a restart of the application does not forget what screens may still ask
 * for, and every node shares the same ids. One sorted set per department, scored by the event id, holds the last
 * {@link EncounterConstants#REPLAY_BUFFER_EVENTS_PER_DEPARTMENT} events as JSON; it expires on its own a little after the replay window.
 * There is deliberately no in-process copy.
 */
@Component
public class RedisQueueEventBuffer implements QueueEventBuffer {

    private static final Logger log = LoggerFactory.getLogger(RedisQueueEventBuffer.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public RedisQueueEventBuffer(StringRedisTemplate redis, ObjectMapper objectMapper, Clock clock) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    public QueueStreamEvent appendQueuedEvent(QueueItemResponse event) {
        return append(event.departmentCode(), (id, at) -> new QueueStreamEvent(id, at, event));
    }

    @Override
    public QueueStreamEvent appendCalledEvent(EncounterCalledEvent event) {
        return append(event.departmentCode(), (id, at) -> new QueueStreamEvent(id, at, event));
    }

    @Override
    public QueueStreamEvent appendAutoLockedEvent(EncounterAutoLockedEvent event) {
        return append(event.departmentCode(), (id, at) -> new QueueStreamEvent(id, at, event));
    }

    private QueueStreamEvent append(String departmentCode, BiFunction<Long, Instant, QueueStreamEvent> eventWithId) {
        Long id = redis.opsForValue().increment(RedisKeys.QUEUE_EVENT_SEQUENCE);
        if (id == null) {
            throw new IllegalStateException("Redis returned no id for the queue event");
        }
        QueueStreamEvent streamEvent = eventWithId.apply(id, clock.instant());
        try {
            String key = redisKeyOf(departmentCode);
            redis.opsForZSet().add(key, objectMapper.writeValueAsString(streamEvent), id);
            // keep the newest events only; ranks count from the lowest score
            redis.opsForZSet().removeRange(key, 0, -(EncounterConstants.REPLAY_BUFFER_EVENTS_PER_DEPARTMENT + 1L));
            redis.expire(key, EncounterConstants.REPLAY_WINDOW.multipliedBy(2));
        } catch (RuntimeException e) {
            log.warn("Queue event {} could not be kept for replay: {}", id, e.toString());
        }
        return streamEvent;
    }

    @Override
    public List<QueueStreamEvent> findEventsAfter(Collection<String> departmentCodes, long afterId) {
        Instant oldestAcceptedTime = clock.instant().minus(EncounterConstants.REPLAY_WINDOW);
        List<QueueStreamEvent> events = new ArrayList<>();
        try {
            for (String departmentCode : departmentCodes) {
                Set<String> serializedEvents = redis.opsForZSet().rangeByScore(redisKeyOf(departmentCode), afterId + 1D, Double.POSITIVE_INFINITY);
                if (serializedEvents == null) {
                    continue;
                }
                for (String serializedEvent : serializedEvents) {
                    try {
                        QueueStreamEvent storedEvent = objectMapper.readValue(serializedEvent, QueueStreamEvent.class);
                        if (!storedEvent.at().isBefore(oldestAcceptedTime)) {
                            events.add(storedEvent);
                        }
                    } catch (RuntimeException unreadable) {
                        // an entry written by another version of the application: skip it
                        log.debug("Skipping an unreadable queue event: {}", unreadable.toString());
                    }
                }
            }
        } catch (RuntimeException e) {
            log.warn("Queue events could not be read for replay, the screen reads the queue instead: {}", e.toString());
            return List.of();
        }
        events.sort(Comparator.comparingLong(QueueStreamEvent::id));
        return events;
    }

    private static String redisKeyOf(String departmentCode) {
        return RedisKeys.QUEUE_EVENTS + departmentCode;
    }
}
