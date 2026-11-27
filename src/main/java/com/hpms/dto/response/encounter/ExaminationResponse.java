package com.hpms.dto.response.encounter;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;

/**
 * An examination as the doctor's screen shows it: who the patient is, the visit, and what has been saved so far.
 * Nothing that reaches the patient (citizen ID, phone numbers, address) is part of it. A value that was never saved is
 * {@code null}.
 *
 * @param editable  whether the doctor can save changes now, decided by the server: {@code true} only while the visit is
 *                  in progress and not locked. The screen follows it instead of repeating the rule
 * @param startedAt when the doctor called the patient in; {@code null} for a visit under way before it was recorded
 * @param savedAt   when the save that produced this answer was made; present only in the answer to a save
 */
public record ExaminationResponse(
        String encounterId,
        String status,
        boolean editable,
        Patient patient,
        Integer queueNumber,
        String departmentCode,
        Instant startedAt,
        String chiefComplaint,
        String clinicalSymptoms,
        Diagnosis preliminaryDiagnosis,
        Diagnosis finalDiagnosis,
        @JsonInclude(JsonInclude.Include.NON_NULL) Instant savedAt
) {

    /** The patient of the visit; the age instead of the date of birth. */
    public record Patient(String patientId, String fullName, int age, String gender) {
    }

    /** A diagnosis chosen from the ICD-10 catalog: the code that is saved and its name, taken from the catalog. */
    public record Diagnosis(String icd10Code, String diseaseName) {
    }
}
