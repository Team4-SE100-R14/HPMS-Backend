package com.hpms.service.prescription.rxcheck;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Keeps a prescription from waiting for RxCheck while RxCheck is down.
 * <ul>
 *   <li><b>Closed</b>: every call goes out. Failures that follow each other without a success are counted, and
 *       reaching the threshold opens the breaker.</li>
 *   <li><b>Open</b>: no call goes out for the open duration.</li>
 *   <li><b>Half-open</b>: after that, exactly one call goes out as a probe. Its success closes the breaker, its
 *       failure opens it again.</li>
 * </ul>
 * A rate limit answer is not a failure: it only pauses the calls. The state belongs to this application node. Every
 * call allowed by {@link #tryAcquireCall()} must be followed by exactly one of the {@code record} methods.
 */
@Component
public class RxCheckCircuitBreaker {

    private static final Logger log = LoggerFactory.getLogger(RxCheckCircuitBreaker.class);

    private final int failureThreshold;
    private final Duration openDuration;
    private final Duration rateLimitCooldown;
    private final Clock clock;

    private int consecutiveFailures;
    /** When a probe may go out; {@code null} while the breaker is closed. */
    private Instant openUntil;
    private boolean probeInFlight;
    /** When calls may go out again after a rate limit answer; {@code null} when there is no pause. */
    private Instant pausedUntil;

    public RxCheckCircuitBreaker(RxCheckProperties properties, Clock clock) {
        this.failureThreshold = properties.failureThreshold();
        this.openDuration = properties.openDuration();
        this.rateLimitCooldown = properties.rateLimitCooldown();
        this.clock = clock;
    }

    /** Whether a call may go out now. When the open duration is over, the first caller gets the only probe. */
    public synchronized boolean tryAcquireCall() {
        Instant now = clock.instant();
        if (pausedUntil != null) {
            if (now.isBefore(pausedUntil)) {
                return false;
            }
            pausedUntil = null;
        }
        if (openUntil == null) {
            return true;
        }
        if (probeInFlight || now.isBefore(openUntil)) {
            return false;
        }
        probeInFlight = true;
        return true;
    }

    /** RxCheck answered: the failures are forgotten and the breaker closes. */
    public synchronized void recordSuccess() {
        if (openUntil != null) {
            log.info("RxCheck answers again; the circuit breaker is closed");
        }
        consecutiveFailures = 0;
        openUntil = null;
        probeInFlight = false;
    }

    /** RxCheck could not be reached, answered too late or reported an error of its own. */
    public synchronized void recordFailure() {
        if (openUntil != null) {
            // A call that left before the breaker opened does not make it stay open any longer.
            if (probeInFlight) {
                open("the probe failed");
            }
            return;
        }
        consecutiveFailures++;
        if (consecutiveFailures >= failureThreshold) {
            open(consecutiveFailures + " failures in a row");
        }
    }

    /** RxCheck refused the call because of its rate limit: calls pause and the failure count stays as it is. */
    public synchronized void recordRateLimited() {
        pausedUntil = clock.instant().plus(rateLimitCooldown);
        probeInFlight = false;
        log.warn("RxCheck rate limit reached; no calls for {} seconds", rateLimitCooldown.toSeconds());
    }

    /** The call was given up on this side, which says nothing about RxCheck. A probe may be tried again. */
    public synchronized void recordAbandoned() {
        probeInFlight = false;
    }

    private void open(String cause) {
        consecutiveFailures = 0;
        probeInFlight = false;
        openUntil = clock.instant().plus(openDuration);
        log.warn("RxCheck circuit breaker is open for {} seconds: {}", openDuration.toSeconds(), cause);
    }
}
