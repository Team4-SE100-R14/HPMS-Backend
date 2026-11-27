package com.hpms.dto.response.encounter;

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
}
