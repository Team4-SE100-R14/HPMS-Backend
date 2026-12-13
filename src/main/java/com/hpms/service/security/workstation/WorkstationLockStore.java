package com.hpms.service.security.workstation;

import java.time.Duration;
import java.time.Instant;

/**
 * Tracks temporary workstation screen locks and consecutive failed unlock attempts per session.
 */
public interface WorkstationLockStore {

    /** Marks a session as locked until {@code until} and clears any prior unlock failure count. */
    void lockSession(String sessionId, Instant until);

    /** Returns {@code true} while the workstation screen for {@code sessionId} is locked. */
    boolean isSessionLocked(String sessionId);

    /** Returns the current number of consecutive failed unlock attempts for {@code sessionId}. */
    int getFailedUnlockAttempts(String sessionId);

    /** Increments and returns the consecutive failed unlock attempt count within {@code ttl}. */
    int recordFailedUnlockAttempt(String sessionId, Duration ttl);

    /** Removes both the workstation lock flag and any recorded unlock failure attempts. */
    void clearLock(String sessionId);
}
