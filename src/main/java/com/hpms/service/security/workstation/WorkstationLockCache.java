package com.hpms.service.security.workstation;

import java.util.Optional;

/**
 * Fast copy of the workstation lock state of each session. The session row in the database is the source of
 * truth: a miss or an unreachable cache only means the database has to be asked.
 */
public interface WorkstationLockCache {

    /** Returns the cached lock state, or empty when nothing is cached or the cache cannot be reached. */
    Optional<Boolean> find(String sessionId);

    /** Remembers the lock state of a session for a short while; failures are ignored. */
    void put(String sessionId, boolean locked);
}
