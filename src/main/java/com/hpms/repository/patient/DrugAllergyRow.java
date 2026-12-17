package com.hpms.repository.patient;

import java.time.LocalDate;

/** One drug allergy of a patient as the portal shows it: what it is, how severe, and what it looked like. */
public record DrugAllergyRow(
        String allergyId,
        String activeIngredient,
        String severity,
        String clinicalManifestation,
        LocalDate recordedDate
) {
}
