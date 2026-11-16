package com.hpms.service.encounter;

import java.time.LocalDate;

/**
 * Hands out the order of a visit inside a department's queue for one day (1, 2, 3, ...). The numbers live in the
 * database, so a restart of the application never loses or repeats one.
 */
public interface QueueNumberAllocator {

    /**
     * Takes the next number. Must be called inside the transaction that stores the visit, so the number and the visit
     * commit or roll back together: a number taken by a transaction that rolls back is given out again (no gaps).
     * Concurrent callers for the same department and day wait for each other and receive consecutive numbers.
     */
    int next(String departmentCode, LocalDate day);
}
