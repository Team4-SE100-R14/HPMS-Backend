package com.hpms.dto.response.encounter;

import com.hpms.entity.consultation.Icd10Diagnosis;

/**
 * One code of the ICD-10 catalog offered to a doctor who is typing a diagnosis. The doctor chooses one of these; the
 * code is what is saved, and the name is always taken from the catalog, never typed.
 */
public record Icd10SuggestionResponse(
        String icd10Code,
        String diseaseNameVi,
        String diseaseNameEn,
        String specialtyGroup
) {

    /** Maps from an Icd10Diagnosis catalog entity to the Icd10SuggestionResponse DTO. */
    public static Icd10SuggestionResponse from(Icd10Diagnosis diagnosis) {
        return new Icd10SuggestionResponse(
                diagnosis.getIcd10Code(),
                diagnosis.getDiseaseNameVi(),
                diagnosis.getDiseaseNameEn(),
                diagnosis.getSpecialtyGroup()
        );
    }
}
