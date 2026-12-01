package com.hpms.entity.prescription;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One element of {@code medication_safety_check.warning_list_json}, the append-only snapshot of a safety check
 * (see {@link MedicationSafetyCheck#getWarningListJson()}). Pure data: building it from a conflict and turning it
 * back into what the API returns is done by {@code com.hpms.mapper.PrescriptionMapper}.
 * <p>
 * Besides the warning card shown to the doctor, it keeps the structured conflict behind the card (the allergen, or
 * the two interacting ingredients), so that reading the snapshot back gives the same allergy and interaction details
 * the evaluation returned. Rows written before these fields existed only have the four card fields: they still read,
 * and simply yield no structured conflict. Absent fields are left out of the JSON.
 *
 * @param warningType           {@code ALLERGY}, {@code INTERACTION} or {@code INTERACTION_UNVERIFIED}
 * @param severity              severity shown on the card
 * @param title                 card title
 * @param message               card body
 * @param activeIngredient      allergy only: the prescribed ingredient the patient reacts to
 * @param clinicalManifestation allergy only: the recorded reaction
 * @param ingredientA           interaction only: first ingredient of the pair
 * @param ingredientB           interaction only: second ingredient of the pair
 * @param source                interaction only: where the interaction came from (local cache or RxCheck);
 *                              absent on an unverified pair
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record StoredSafetyWarning(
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
}
