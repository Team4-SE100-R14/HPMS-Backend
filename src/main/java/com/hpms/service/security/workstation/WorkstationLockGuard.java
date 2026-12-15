package com.hpms.service.security.workstation;

import com.hpms.exception.AppException;
import com.hpms.exception.AuthErrorCode;
import com.hpms.repository.auth.SessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Collection;
import java.util.Optional;

/**
 * Answers whether the workstation of a session is locked. Redis is asked first; on a miss or a Redis outage the
 * session table is read, so a locked workstation never counts as unlocked because the cache is down.
 */
@Component
public class WorkstationLockGuard {

    private static final Logger log = LoggerFactory.getLogger(WorkstationLockGuard.class);

    private final WorkstationLockCache cache;
    private final SessionRepository sessionRepository;

    /** Creates the guard over the cache and the session table. */
    public WorkstationLockGuard(WorkstationLockCache cache, SessionRepository sessionRepository) {
        this.cache = cache;
        this.sessionRepository = sessionRepository;
    }

    /** Tells whether the session is locked; throws when neither the cache nor the database can answer. */
    public boolean isLocked(String sessionId) {
        Optional<Boolean> cached = cache.find(sessionId);
        if (cached.isPresent()) {
            return cached.get();
        }
        boolean locked;
        try {
            locked = sessionRepository.existsLockedWorkstationInFamilyOf(sessionId);
        } catch (DataAccessException e) {
            log.error("Workstation lock state of a session could not be read: {}", e.toString());
            throw new AppException(AuthErrorCode.WORKSTATION_LOCK_UNAVAILABLE, e);
        }
        cache.putIfAbsent(sessionId, locked);
        return locked;
    }

    /** Updates the cache of every given session once the current transaction has committed the new state. */
    public void rememberAfterCommit(Collection<String> sessionIds, boolean locked) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            sessionIds.forEach(sessionId -> cache.put(sessionId, locked));
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                sessionIds.forEach(sessionId -> cache.put(sessionId, locked));
            }
        });
    }
}
