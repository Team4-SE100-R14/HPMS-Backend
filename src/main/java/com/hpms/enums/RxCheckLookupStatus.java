package com.hpms.enums;

/**
 * Outcome of one drug-drug interaction lookup against the external RxCheck service.
 * <p>
 * The distinction between {@link #NO_INTERACTION} and {@link #UNAVAILABLE} is clinically significant: the first is a
 * verified "this pair is safe as far as RxCheck knows", the second means the pair was never verified (outage,
 * timeout, HTTP error, unknown drug or missing configuration) and must not be reported as a clean check.
 */
public enum RxCheckLookupStatus {

    /** RxCheck answered and reported a known interaction for the pair. */
    INTERACTION_FOUND,

    /** RxCheck answered and holds no interaction record for the pair. */
    NO_INTERACTION,

    /** The pair could not be verified: the service was unreachable, failed, or is not configured. */
    UNAVAILABLE
}
