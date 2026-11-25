package com.hpms.service.encounter;

import com.hpms.dto.response.encounter.QueueItemResponse;

import java.time.Instant;

/**
 * An event of the real-time stream: the message, the id a screen reports back in {@code Last-Event-ID}, and when it
 * was sent. Ids grow without gaps for one running system, so "everything after id 41" is well defined.
 */
public record QueueStreamEvent(long id, Instant at, QueueItemResponse event) {
}
