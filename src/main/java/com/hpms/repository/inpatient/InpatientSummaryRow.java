package com.hpms.repository.inpatient;

import java.time.Instant;

/**
 * One inpatient admission as the portal's list reads it: where and when, the diagnosis written at admission, the ICD-10
 * diagnosis on the record with its standard name, and the conclusion written at discharge. Every part but the id,
 * the department and the admission may be missing, so each can be {@code null}.
 */
public record InpatientSummaryRow(String inpatientId, String departmentName, Instant admissionDateTime,
                                  Instant dischargeDateTime, String admissionDiagnosis, String icd10Code,
                                  String diseaseName, String dischargeConclusion) {
}
