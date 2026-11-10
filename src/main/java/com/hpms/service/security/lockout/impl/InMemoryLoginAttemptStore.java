package com.hpms.service.security.lockout.impl;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.PropertyKeys;
import com.hpms.service.security.lockout.LoginAttemptStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Single-node {@link LoginAttemptStore}, selected with {@code app.security.login-attempt-store=memory} (tests,
 * or a deployment without Redis). Counters are lost on restart and are not shared between nodes, so with
 * several nodes an attacker gets the limit once per node.
 */
@Component
@ConditionalOnProperty(name = PropertyKeys.LOGIN_ATTEMPT_STORE, havingValue = PropertyKeys.STORE_MEMORY)
public class InMemoryLoginAttemptStore implements LoginAttemptStore {

    private static final int PURGE_THRESHOLD = 10_000;

    private record State(int failures, Instant lockedUntil, Instant expiresAt) {
    }

    private final ConcurrentHashMap<String, State> states = new ConcurrentHashMap<>();
    private final Clock clock;

    public InMemoryLoginAttemptStore(Clock clock) {
        this.clock = clock;
    }

    @Override
    public boolean isLocked(String key) {
        State state = states.get(key);
        Instant now = clock.instant();
        return state != null && state.lockedUntil() != null && now.isBefore(state.lockedUntil());
    }

    @Override
    public boolean recordFailure(String key) {
        Instant now = clock.instant();
        purgeIfLarge(now);
        boolean[] locked = {false};
        states.compute(key, (k, current) -> {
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

    @Override
    public void reset(String key) {
        states.remove(key);
    }

    private void purgeIfLarge(Instant now) {
        if (states.size() > PURGE_THRESHOLD) {
            states.values().removeIf(state -> now.isAfter(state.expiresAt()));
        }
    }
}
