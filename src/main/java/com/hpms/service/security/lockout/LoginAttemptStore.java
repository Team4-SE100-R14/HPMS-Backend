package com.hpms.service.security.lockout;

import com.hpms.service.security.lockout.impl.InMemoryLoginAttemptStore;
import com.hpms.service.security.lockout.impl.RedisLoginAttemptStore;

/**
 * Where failed-login counters and account locks are kept. {@link LoginAttemptTracker} is the only caller and
 * hands every implementation an already normalised key (trimmed, lower case).
 *
 * <p>{@link RedisLoginAttemptStore} shares the state between nodes and across restarts;
 * {@link InMemoryLoginAttemptStore} keeps it in one process (selected with
 * {@code app.security.login-attempt-store=memory}).
 */
public interface LoginAttemptStore {

    /** Whether the key is inside a lock window right now. */
    boolean isLocked(String key);

    /**
     * Records a failed attempt. Failures count while they are consecutive: each one renews the window, and the
     * counter starts again from one once the window has passed without a failure.
     *
     * @param maxFailures how many consecutive failures lock the key (it depends on the group of the account)
     * @return {@code true} if this failure was the one that locked the key
     * @throws com.hpms.exception.AppException if the attempt cannot be counted; the caller must then refuse the
     *         request rather than let it through unchecked
     */
    boolean recordFailure(String key, int maxFailures);

    /** Forgets the failures and lifts any lock (successful login, password change, administrator unlock). */
    void reset(String key);
}
