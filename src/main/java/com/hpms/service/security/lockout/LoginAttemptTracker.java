package com.hpms.service.security.lockout;

import com.hpms.constant.AuthConstants;
import com.hpms.service.security.lockout.impl.InMemoryLoginAttemptStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Locale;

/**
 * Brute-force guard for password login: a number of consecutive failures lock the key for
 * {@link AuthConstants#LOCK_DURATION}. The number depends on the group of the account
 * ({@link AuthConstants#MAX_FAILED_LOGIN_ATTEMPTS_PATIENT} for a patient,
 * {@link AuthConstants#MAX_FAILED_LOGIN_ATTEMPTS_STAFF} for the staff) and is given by the caller.
 *
 * <p>This class keeps the rules that do not depend on where the counters live (key normalisation) and
 * delegates the counting to a {@link LoginAttemptStore}: Redis by default, so locks survive restarts and apply
 * on every node, or memory for a single node.
 */
@Component
public class LoginAttemptTracker {

    private final LoginAttemptStore store;

    /** Tracker on top of the store selected by {@code app.security.login-attempt-store}. */
    @Autowired
    public LoginAttemptTracker(LoginAttemptStore store) {
        this.store = store;
    }

    /** Stand-alone single-node tracker (unit tests, tools): counters live in this object's memory. */
    public LoginAttemptTracker(Clock clock) {
        this(new InMemoryLoginAttemptStore(clock));
    }

    public boolean isLocked(String username) {
        return store.isLocked(key(username));
    }

    /**
     * Records a failed attempt.
     *
     * @param maxFailures how many consecutive failures lock the account of this group
     * @return {@code true} if this failure caused the account to become locked
     */
    public boolean recordFailure(String username, int maxFailures) {
        return store.recordFailure(key(username), maxFailures);
    }

    public void reset(String username) {
        store.reset(key(username));
    }

    private static String key(String username) {
        return username.trim().toLowerCase(Locale.ROOT);
    }
}
