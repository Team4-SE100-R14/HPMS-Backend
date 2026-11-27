package com.hpms.repository.consultation;

import java.time.LocalDate;

/**
 * The queue counters: for each department and reception day, the number of the last visit that joined its queue. They
 * live in the {@code queue_counter} table, so a restart of the application never loses or repeats a number.
 */
public interface QueueCounterRepository {

    /**
     * Takes the next queue number (1, 2, 3, ...) of the department for the day. Must be called inside the transaction
     * that stores the visit, so the number and the visit commit or roll back together: a number taken by a transaction
     * that rolls back is given out again (no gaps). Concurrent callers for the same department and day wait for each
     * other and receive consecutive numbers.
     */
    int nextQueueNumber(String departmentCode, LocalDate day);
}
