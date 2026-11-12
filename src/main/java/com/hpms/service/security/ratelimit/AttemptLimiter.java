package com.hpms.service.security.ratelimit;

import java.time.Duration;

/**
 * Counts attempts at something an anonymous caller can try repeatedly (guessing the details that prove who
 * a patient is) and says when it is too many.
 */
public interface AttemptLimiter {

    /**
     * Records one attempt under the key.
     *
     * @return {@code true} while the attempts in the current window, this one included, do not exceed
     *         {@code maxAttempts}; {@code false} once they do. The window starts with the first attempt.
     * @throws com.hpms.exception.AppException if the attempts cannot be counted; callers must then refuse the
     *         request rather than let it through unchecked
     */
    boolean tryAcquire(String key, int maxAttempts, Duration window);
}
