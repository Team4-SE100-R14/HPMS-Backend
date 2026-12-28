package com.hpms.dto.response.encounter;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.enums.EncounterStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.List;

/**
 * An examination as the doctor's screen shows it: who the patient is, the visit, and what has been saved so far.
 * Sensitive identity numbers ({@code citizenIdMasked}, {@code phoneNumberMasked}, {@code emergencyContactPhoneMasked})
 * are display-masked server-side per REQ-ADM-05; revealing full values goes through the audited unmask endpoint
 * (REQ-ADM-06). {@code healthInsuranceNumber} is outside the masking scope and returned in plaintext when present.
 * A value that was never saved is {@code null}.
 *
 * @param status    the status of the visit; {@code AUTO_LOCKED} when the system closed it after 24 hours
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
        List<Diagnosis> secondaryPreliminaryDiagnoses,
        List<Diagnosis> secondaryFinalDiagnoses,
        @JsonInclude(JsonInclude.Include.NON_NULL) Instant savedAt
) {

    public ExaminationResponse {
        secondaryPreliminaryDiagnoses = secondaryPreliminaryDiagnoses == null
                ? List.of() : List.copyOf(secondaryPreliminaryDiagnoses);
        secondaryFinalDiagnoses = secondaryFinalDiagnoses == null
                ? List.of() : List.copyOf(secondaryFinalDiagnoses);
    }

    public ExaminationResponse(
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
            Instant savedAt
    ) {
        this(encounterId, status, editable, patient, queueNumber, departmentCode, startedAt,
                chiefComplaint, clinicalSymptoms, preliminaryDiagnosis, finalDiagnosis,
                List.of(), List.of(), savedAt);
    }

    /** Maps from a ClinicalEncounter entity to the ExaminationResponse DTO projection. */
    public static ExaminationResponse from(ClinicalEncounter encounter, boolean editable,
                                           LocalDate hospitalToday, Instant savedAt,
                                           String citizenIdMasked, String phoneNumberMasked,
                                           String healthInsuranceNumber, String emergencyContactName,
                                           String emergencyContactPhoneMasked) {
        return from(encounter, editable, hospitalToday, savedAt, citizenIdMasked, phoneNumberMasked,
                healthInsuranceNumber, emergencyContactName, emergencyContactPhoneMasked,
                List.of(), List.of());
    }

    /** Maps from a ClinicalEncounter entity plus its secondary diagnoses to the ExaminationResponse DTO. */
    public static ExaminationResponse from(ClinicalEncounter encounter, boolean editable,
                                           LocalDate hospitalToday, Instant savedAt,
                                           String citizenIdMasked, String phoneNumberMasked,
                                           String healthInsuranceNumber, String emergencyContactName,
                                           String emergencyContactPhoneMasked,
                                           List<Diagnosis> secondaryPreliminaryDiagnoses,
                                           List<Diagnosis> secondaryFinalDiagnoses) {
        return new ExaminationResponse(
                encounter.getEncounterId(),
                EncounterStatus.reportedStatus(encounter.getStatus(), encounter.getClosureNote()),
                editable,
                Patient.from(encounter.getPatient(), hospitalToday, citizenIdMasked, phoneNumberMasked,
                        healthInsuranceNumber, emergencyContactName, emergencyContactPhoneMasked),
                encounter.getQueueNumber(),
                encounter.getDepartment() == null ? null : encounter.getDepartment().getDepartmentCode(),
                encounter.getStartedAt(),
                encounter.getChiefComplaint(),
                encounter.getClinicalSymptoms(),
                Diagnosis.from(encounter.getPreliminaryDiagnosis()),
                Diagnosis.from(encounter.getFinalDiagnosis()),
                secondaryPreliminaryDiagnoses,
                secondaryFinalDiagnoses,
                savedAt
        );
    }

    /**
     * The patient of the visit; the age instead of the date of birth. CCCD, phone and emergency contact phone are
     * display-masked (REQ-ADM-05), while health insurance number is shown in plaintext when present.
     */
    public record Patient(
            String patientId,
            String fullName,
            int age,
            String gender,
            String citizenIdMasked,
            String phoneNumberMasked,
            String healthInsuranceNumber,
            String emergencyContactName,
            String emergencyContactPhoneMasked
    ) {

        public static Patient from(com.hpms.entity.patient.Patient patient, LocalDate hospitalToday,
                                   String citizenIdMasked, String phoneNumberMasked,
                                   String healthInsuranceNumber, String emergencyContactName,
                                   String emergencyContactPhoneMasked) {
            if (patient == null) {
                return null;
            }
            int age = patient.getDateOfBirth() == null ? 0
                    : Period.between(patient.getDateOfBirth(), hospitalToday).getYears();
            return new Patient(patient.getPatientId(), patient.getFullName(), age, patient.getGender(),
                    citizenIdMasked, phoneNumberMasked, healthInsuranceNumber, emergencyContactName,
                    emergencyContactPhoneMasked);
        }
    }

    /** A diagnosis chosen from the ICD-10 catalog: the code that is saved and its name, taken from the catalog. */
    public record Diagnosis(String icd10Code, String diseaseName) {

        public static Diagnosis from(Icd10Diagnosis diagnosis) {
            return diagnosis == null ? null
                    : new Diagnosis(diagnosis.getIcd10Code(), diagnosis.getDiseaseNameVi());
        }
    }
}
