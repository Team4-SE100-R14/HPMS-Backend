package com.hpms.service.security.workstation;

import java.util.Optional;

/**
 * Fast copy of the workstation lock state of each session. The session row in the database is the source of
 * truth: a miss or an unreachable cache only means the database has to be asked.
 */
public interface WorkstationLockCache {

    /** Returns the cached lock state, or empty when nothing is cached or the cache cannot be reached. */
    Optional<Boolean> find(String sessionId);

    /** Remembers the state a lock or an unlock has just committed, replacing any older one; failures are ignored. */
    void put(String sessionId, boolean locked);

    /**
     * Remembers a state read from the database only when nothing is cached yet, so a slow read cannot replace the
     * newer state of a lock or an unlock; failures are ignored.
     */
    void putIfAbsent(String sessionId, boolean locked);
}
