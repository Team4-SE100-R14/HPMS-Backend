package com.hpms.dto.response.patient;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * A completed outpatient visit as the patient sees it. The conclusion and the doctor's instructions are separate
 * texts. Only the prescriptions that stand are listed (a prescription replaced by a later one is left out), and the
 * results are those of the completed paraclinical services. Files are described, never linked: a file is opened
 * through its own call.
 *
 * @param status {@code COMPLETED}, or {@code AUTO_LOCKED} when the system closed the visit after 24 hours; such a visit
 *               may have no doctor, diagnosis or conclusion
 */
public record PatientEncounterDetailResponse(
        String encounterId,
        LocalDate examDate,
        Instant completedAt,
        String status,
        Doctor doctor,
        DiagnosisResponse diagnosis,
        List<DiagnosisResponse> secondaryDiagnoses,
        String conclusion,
        String doctorInstructions,
        List<Prescription> prescriptions,
        List<ParaclinicalResult> paraclinicalResults
) {

    public PatientEncounterDetailResponse {
        secondaryDiagnoses = secondaryDiagnoses == null ? List.of() : List.copyOf(secondaryDiagnoses);
    }

    public PatientEncounterDetailResponse(
            String encounterId,
            LocalDate examDate,
            Instant completedAt,
            String status,
            Doctor doctor,
            DiagnosisResponse diagnosis,
            String conclusion,
            String doctorInstructions,
            List<Prescription> prescriptions,
            List<ParaclinicalResult> paraclinicalResults
    ) {
        this(encounterId, examDate, completedAt, status, doctor, diagnosis, List.of(),
                conclusion, doctorInstructions, prescriptions, paraclinicalResults);
    }

    public record Doctor(String fullName, String departmentName) {
    }

    public record Prescription(String prescriptionCode, Instant prescribedAt, List<Medicine> medicines) {
    }

    /** One medicine of a prescription; {@code unit} is the unit the quantity is counted in. */
    public record Medicine(String medicationName, String activeIngredient, String strength, Integer quantity,
                           String unit, String usageFrequency, String dosageInstructions, String administrationRoute,
                           Integer durationDays) {
    }

    public record ParaclinicalResult(String detailId, String serviceName, String serviceType, Instant completedAt,
                                     String quantitativeResult, String qualitativeConclusion,
                                     List<Attachment> attachments) {
    }

    public record Attachment(String attachmentId, String fileName, String mimeType, long sizeBytes) {
    }
}
