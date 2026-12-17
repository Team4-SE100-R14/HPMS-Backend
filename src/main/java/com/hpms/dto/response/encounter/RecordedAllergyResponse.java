package com.hpms.dto.response.encounter;

import com.hpms.entity.patient.DrugAllergyHistory;

import java.time.LocalDate;

/**
 * The allergy that was just recorded. {@code matchesFormulary} is {@code false} when no medication that can be
 * prescribed contains the substance: the name may be misspelled, and the safety check would then not find it.
 */
public record RecordedAllergyResponse(String allergyId, String activeIngredient, String severity,
                                      String manifestation, LocalDate recordedDate, boolean matchesFormulary) {

    public static RecordedAllergyResponse from(DrugAllergyHistory allergy, boolean matchesFormulary) {
        return new RecordedAllergyResponse(allergy.getAllergyId(), allergy.getActiveIngredient(),
                allergy.getSeverity(), allergy.getClinicalManifestation(), allergy.getRecordedDate(),
                matchesFormulary);
    }
}
