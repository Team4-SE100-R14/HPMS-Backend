package com.hpms.dto.response.patient;

/** A diagnosis from the ICD-10 catalog: the code and the standard name. */
public record DiagnosisResponse(String icd10Code, String diseaseName) {
}
