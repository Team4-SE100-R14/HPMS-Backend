package com.hpms.repository.consultation;

import java.time.Instant;

/**
 * One chronic disease of a patient as the portal reads it: the ICD-10 code and name, and when it was first and last
 * diagnosed in a signed visit.
 */
public record ChronicConditionRow(String icd10Code, String diseaseName, Instant firstDiagnosedAt,
                                  Instant lastDiagnosedAt) {
}
