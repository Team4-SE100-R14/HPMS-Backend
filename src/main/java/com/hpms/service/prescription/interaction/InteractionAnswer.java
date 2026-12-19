package com.hpms.service.prescription.interaction;

import com.hpms.enums.DdiSeverity;

/**
 * What RxCheck answered about one pair of ingredients, in the terms of the hospital. A lookup that failed is not an
 * answer and has no such object.
 *
 * @param interactionFound whether the two ingredients interact
 * @param severity         how severe the interaction is; {@code null} when there is none
 * @param description      what the interaction does; {@code null} when there is none
 */
public record InteractionAnswer(boolean interactionFound, DdiSeverity severity, String description) {

    /** An interaction without a severity would pass as harmless, so it is refused, also when read from the cache. */
    public InteractionAnswer {
        if (interactionFound != (severity != null)) {
            throw new IllegalArgumentException("A severity is present exactly when an interaction was found");
        }
    }

    public static InteractionAnswer found(DdiSeverity severity, String description) {
        return new InteractionAnswer(true, severity, description);
    }

    public static InteractionAnswer none() {
        return new InteractionAnswer(false, null, null);
    }
}
