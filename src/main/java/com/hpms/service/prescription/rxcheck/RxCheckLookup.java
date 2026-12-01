package com.hpms.service.prescription.rxcheck;

import com.hpms.enums.RxCheckLookupStatus;

/**
 * Result of one RxCheck interaction lookup. Unlike an {@code Optional}, it tells a verified "no interaction" apart
 * from a lookup that never completed, so the safety check can warn the clinician about pairs it could not verify.
 *
 * @param status      what the lookup established about the pair
 * @param interaction the interaction details; present only when {@code status} is {@code INTERACTION_FOUND}
 */
public record RxCheckLookup(RxCheckLookupStatus status, RxCheckInteractionResult interaction) {

    private static final RxCheckLookup NO_INTERACTION = new RxCheckLookup(RxCheckLookupStatus.NO_INTERACTION, null);
    private static final RxCheckLookup UNAVAILABLE = new RxCheckLookup(RxCheckLookupStatus.UNAVAILABLE, null);

    public RxCheckLookup {
        if (status == null) {
            throw new IllegalArgumentException("An RxCheck lookup always has a status");
        }
        if ((status == RxCheckLookupStatus.INTERACTION_FOUND) != (interaction != null)) {
            throw new IllegalArgumentException("Interaction details are present exactly when an interaction was found");
        }
    }

    /** RxCheck reported an interaction for the pair. */
    public static RxCheckLookup interactionFound(RxCheckInteractionResult interaction) {
        return new RxCheckLookup(RxCheckLookupStatus.INTERACTION_FOUND, interaction);
    }

    /** RxCheck answered and has no interaction on record for the pair. */
    public static RxCheckLookup noInteraction() {
        return NO_INTERACTION;
    }

    /** The pair could not be verified against RxCheck. */
    public static RxCheckLookup unavailable() {
        return UNAVAILABLE;
    }

    public boolean isInteractionFound() {
        return status == RxCheckLookupStatus.INTERACTION_FOUND;
    }

    public boolean isUnavailable() {
        return status == RxCheckLookupStatus.UNAVAILABLE;
    }
}
