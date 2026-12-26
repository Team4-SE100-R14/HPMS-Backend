package com.hpms.dto.response.inpatient;

import java.time.Instant;

/**
 * An inpatient record just created from an examination: where the patient waits (the treatment department), who is
 * in charge, why the patient is admitted, and how the visit it came from was closed.
 *
 * @param inpatientId             the code of the record, {@code BA-YY-xxxx}
 * @param status                  {@code INITIALIZED}: admitted, waiting for a bed
 * @param patientId               the patient admitted
 * @param treatmentDepartmentCode the department that treats the patient
 * @param indicatedAt             when the admission was ordered
 */
public record AdmissionResponse(
        String inpatientId,
        String status,
        String patientId,
        String treatmentDepartmentCode,
        DoctorSummary attendingDoctor,
        String admissionDiagnosis,
        DiagnosisSummary icd10,
        Instant indicatedAt,
        SourceEncounterSummary sourceEncounter
) {

    /** The doctor in charge of the patient. */
    public record DoctorSummary(String staffId, String fullName) {
    }

    /** A diagnosis of the ICD-10 catalog. */
    public record DiagnosisSummary(String icd10Code, String diseaseName) {
    }

    /** The visit the patient was admitted from, which the admission signed off and locked. */
    public record SourceEncounterSummary(
            String encounterId,
            String status,
            Instant completedAt,
            String disposition,
            String treatmentConclusion
    ) {
        public SourceEncounterSummary(String encounterId, String status, Instant completedAt) {
            this(encounterId, status, completedAt, null, null);
        }
    }
}
