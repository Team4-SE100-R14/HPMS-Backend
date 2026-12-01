package com.hpms.service.prescription.impl;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.hpms.constant.PrescriptionConstants;
import com.hpms.dto.response.prescription.SafetyCheckResponse.AllergyConflictItem;
import com.hpms.dto.response.prescription.SafetyCheckResponse.DdiConflictItem;
import com.hpms.dto.response.prescription.SafetyCheckResponse.SafetyWarningItem;

/**
 * One element of {@code medication_safety_check.warning_list_json}, the append-only snapshot of a safety check.
 * <p>
 * Besides the warning card shown to the doctor, it keeps the structured conflict behind the card (the allergen, or
 * the two interacting ingredients), so that reading the snapshot back gives the same allergy and interaction details
 * the evaluation returned. Rows written before these fields existed only have the four card fields: they still read,
 * and simply yield no structured conflict.
 *
 * @param warningType           {@code ALLERGY}, {@code INTERACTION} or {@code INTERACTION_UNVERIFIED}
 * @param severity              severity shown on the card
 * @param title                 card title
 * @param message               card body
 * @param activeIngredient      allergy only: the prescribed ingredient the patient reacts to
 * @param clinicalManifestation allergy only: the recorded reaction
 * @param ingredientA           interaction only: first ingredient of the pair
 * @param ingredientB           interaction only: second ingredient of the pair
 * @param source                interaction only: where the interaction came from (local cache or RxCheck)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
record StoredSafetyWarning(
        String warningType,
        String severity,
        String title,
        String message,
        String activeIngredient,
        String clinicalManifestation,
        String ingredientA,
        String ingredientB,
        String source
) {

    /** The card for an allergy conflict, keeping the conflict itself. */
    static StoredSafetyWarning ofAllergy(AllergyConflictItem allergy) {
        return new StoredSafetyWarning(
                PrescriptionConstants.WARNING_TYPE_ALLERGY,
                allergy.severity(),
                "Dị ứng hoạt chất: " + allergy.activeIngredient(),
                allergy.explanation(),
                allergy.activeIngredient(),
                allergy.clinicalManifestation(),
                null, null, null);
    }

    /** The card for a drug-drug interaction, keeping the interacting pair. */
    static StoredSafetyWarning ofInteraction(DdiConflictItem interaction) {
        return new StoredSafetyWarning(
                PrescriptionConstants.WARNING_TYPE_INTERACTION,
                interaction.severity(),
                "Tương tác: %s + %s [%s]".formatted(
                        interaction.ingredientA(), interaction.ingredientB(), interaction.severity()),
                interaction.description(),
                null, null,
                interaction.ingredientA(),
                interaction.ingredientB(),
                interaction.source());
    }

    /** The card as the API shows it. */
    SafetyWarningItem toWarningItem() {
        return new SafetyWarningItem(warningType, severity, title, message);
    }

    /** Whether this entry carries a complete allergy conflict (older rows do not). */
    boolean isAllergyConflict() {
        return PrescriptionConstants.WARNING_TYPE_ALLERGY.equals(warningType) && activeIngredient != null;
    }

    /** Whether this entry carries a complete interacting pair (older rows do not). */
    boolean isInteractionConflict() {
        return PrescriptionConstants.WARNING_TYPE_INTERACTION.equals(warningType)
                && ingredientA != null && ingredientB != null;
    }

    AllergyConflictItem toAllergyConflict() {
        return new AllergyConflictItem(activeIngredient, severity, clinicalManifestation, message);
    }

    DdiConflictItem toDdiConflict() {
        return new DdiConflictItem(ingredientA, ingredientB, severity, message, source);
    }
}
