package com.hpms.dto.response.transfer;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.List;

/**
 * The medical summary of a transfer form, gathered from the visit. It is stored with the form when the form is
 * signed, so what is recorded later does not change it.
 *
 * @param treatmentFrom   when the patient was received
 * @param pendingServices the tests ordered whose results are still awaited
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TransferClinicalSummary(
        String departmentName,
        Instant treatmentFrom,
        String chiefComplaint,
        String clinicalSymptoms,
        Diagnosis diagnosis,
        List<Diagnosis> secondaryDiagnoses,
        List<ServiceResult> results,
        List<PendingService> pendingServices,
        List<MedicationLine> medications
) {

    public TransferClinicalSummary {
        secondaryDiagnoses = secondaryDiagnoses == null ? List.of() : List.copyOf(secondaryDiagnoses);
    }

    public TransferClinicalSummary(
            String departmentName,
            Instant treatmentFrom,
            String chiefComplaint,
            String clinicalSymptoms,
            Diagnosis diagnosis,
            List<ServiceResult> results,
            List<PendingService> pendingServices,
            List<MedicationLine> medications
    ) {
        this(departmentName, treatmentFrom, chiefComplaint, clinicalSymptoms, diagnosis, List.of(),
                results, pendingServices, medications);
    }

    /** The final diagnosis, or the preliminary one while there is no final one. */
    public record Diagnosis(String icd10Code, String diseaseName) {
    }

    public record ServiceResult(String serviceName, String quantitativeResult, String conclusion,
                                Instant completedAt) {
    }

    public record PendingService(String serviceName, String status) {
    }

    public record MedicationLine(String name, String activeIngredient, String strength, Integer quantity,
                                 String route, String frequency, String instructions, Integer durationDays) {
    }
}
