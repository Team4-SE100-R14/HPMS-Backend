package com.hpms.service.prescription.interaction;

import com.hpms.dto.response.prescription.SafetyCheckResponse.DdiConflictItem;

import java.util.List;

/**
 * What is known about the interactions between the ingredients of one prescription.
 *
 * @param conflicts       the interactions found
 * @param unverifiedPairs the pairs nobody could answer for: not a conflict, but not a verified "no interaction"
 */
public record InteractionFindings(List<DdiConflictItem> conflicts, List<IngredientPair> unverifiedPairs) {

    public InteractionFindings {
        conflicts = List.copyOf(conflicts);
        unverifiedPairs = List.copyOf(unverifiedPairs);
    }
}
