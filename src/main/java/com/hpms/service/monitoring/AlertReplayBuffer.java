package com.hpms.service.monitoring;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * The numbering and the short memory of the alert stream (UC-REC-05.3.a, 05.3.d). Every broadcast alert gets the next
 * number of one counter shared by all wards, which is its SSE event id; a client that resumes with one Last-Event-ID
 * therefore gets a total order even when its token covers several wards. Each ward keeps its last 5 minutes or 500
 * alerts for replay. Implementations throw a {@link RuntimeException} when the store cannot be reached.
 */
public interface AlertReplayBuffer {

    /** An alert as it was broadcast; {@code json} is the data of its frame. */
    record BufferedEvent(String ward, long sequence, String json) {
    }

    /** The events after a Last-Event-ID, oldest first, and whether they cover everything that was missed. */
    record Replay(List<BufferedEvent> events, boolean complete) {
    }

    /** The next event id. Never repeats, also after Redis lost its data (it resumes from the database). */
    long nextSequence();

    /** Keeps a broadcast alert for replay and drops what is older than the window or beyond the size limit. */
    void append(String ward, long sequence, String json, Instant now);

    /**
     * What the wards broadcast after {@code lastEventId}. {@code complete} is false when something may be missing: the
     * buffer already dropped events newer than the id, the id's alert is older than the window or unknown, or the id
     * is ahead of the counter. The client then reads the unacknowledged alerts instead.
     */
    Replay replay(Collection<String> wards, long lastEventId, Instant now);
}
