package com.hpms.repository.consultation;

import java.time.Instant;

/**
 * One line of a patient's list of visits: when it took place, who examined it, and the final diagnosis. The doctor,
 * the department and the diagnosis may be missing, so each can be {@code null}.
 */
public record PatientEncounterRow(String encounterId, Instant examDateTime, String doctorName, String departmentName,
                                  String icd10Code, String diseaseName) {
}
