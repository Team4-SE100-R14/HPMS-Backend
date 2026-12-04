package com.hpms.dto.response.prescription;

import com.hpms.entity.prescription.Medication;

/**
 * One medication of the hospital formulary offered to a doctor who is typing a name or an active ingredient. The
 * {@code activeIngredient} is what the safety checks work on, whatever brand is chosen; the medication is identified by
 * {@code medicationId} when it is put on a line.
 */
public record MedicationSuggestionResponse(
        String medicationId,
        String medicationCode,
        String commercialName,
        String activeIngredient,
        String dosageForm,
        String dosageStrength,
        String unitOfMeasure,
        String administrationRoute
) {
    /** Maps a Medication entity row into its suggestion DTO projection. */
    public static MedicationSuggestionResponse from(Medication row) {
        return new MedicationSuggestionResponse(
                row.getMedicationId(),
                row.getMedicationCode(),
                row.getCommercialName(),
                row.getActiveIngredient(),
                row.getDosageForm(),
                row.getDosageStrength(),
                row.getUnitOfMeasure(),
                row.getAdministrationRoute()
        );
    }
}
