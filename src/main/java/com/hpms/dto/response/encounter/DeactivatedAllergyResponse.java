package com.hpms.dto.response.encounter;

import com.hpms.entity.patient.DrugAllergyHistory;

import java.time.Instant;

/** The allergy that was just stopped from applying, and when. */
public record DeactivatedAllergyResponse(String allergyId, String activeIngredient, Instant deactivatedAt) {

    public static DeactivatedAllergyResponse from(DrugAllergyHistory allergy) {
        return new DeactivatedAllergyResponse(allergy.getAllergyId(), allergy.getActiveIngredient(),
                allergy.getDeactivatedAt());
    }
}
