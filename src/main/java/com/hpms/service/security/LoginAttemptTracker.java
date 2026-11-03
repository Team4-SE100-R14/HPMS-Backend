package com.hpms.service.security;

import com.hpms.util.AuthConstants;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory brute-force guard for password login: {@value AuthConstants#MAX_FAILED_LOGIN_ATTEMPTS}
 * consecutive failures lock the username for {@code AuthConstants.LOCK_DURATION}.
 */
@Component
public class LoginAttemptTracker {

    private static final int PURGE_THRESHOLD = 10_000;

    private record State(int failures, Instant lockedUntil, Instant expiresAt) {
    }

    private final ConcurrentHashMap<String, State> states = new ConcurrentHashMap<>();
    private final Clock clock;

    public LoginAttemptTracker(Clock clock) {
        this.clock = clock;
    }

    public boolean isLocked(String username) {
        State state = states.get(key(username));
        Instant now = clock.instant();
        return state != null && state.lockedUntil() != null && now.isBefore(state.lockedUntil());
    }

    /**
     * Records a failed attempt.
     *
     * @return {@code true} if this failure caused the account to become locked
     */
    public boolean recordFailure(String username) {
        Instant now = clock.instant();
        purgeIfLarge(now);
        boolean[] locked = {false};
        states.compute(key(username), (k, current) -> {
            int failures = (current == null || now.isAfter(current.expiresAt())) ? 1 : current.failures() + 1;
            if (failures >= AuthConstants.MAX_FAILED_LOGIN_ATTEMPTS) {
                locked[0] = true;
                Instant until = now.plus(AuthConstants.LOCK_DURATION);
                return new State(failures, until, until);
            }
            return new State(failures, null, now.plus(AuthConstants.LOCK_DURATION));
        });
        return locked[0];
    }

    public void reset(String username) {
        states.remove(key(username));
    }

    private void purgeIfLarge(Instant now) {
        if (states.size() > PURGE_THRESHOLD) {
            states.values().removeIf(state -> now.isAfter(state.expiresAt()));
        }
    }

    private static String key(String username) {
        return username.trim().toLowerCase(Locale.ROOT);
    }
}
