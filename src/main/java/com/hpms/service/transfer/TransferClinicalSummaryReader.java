package com.hpms.service.transfer;

import com.hpms.constant.ClinicalConstants;
import com.hpms.dto.response.transfer.TransferClinicalSummary;
import com.hpms.dto.response.transfer.TransferClinicalSummary.Diagnosis;
import com.hpms.dto.response.transfer.TransferClinicalSummary.MedicationLine;
import com.hpms.dto.response.transfer.TransferClinicalSummary.PendingService;
import com.hpms.dto.response.transfer.TransferClinicalSummary.ServiceResult;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.EncounterDiagnosis;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.entity.prescription.Medication;
import com.hpms.entity.prescription.Prescription;
import com.hpms.entity.prescription.PrescriptionDetail;
import com.hpms.enums.EncounterDiagnosisStage;
import com.hpms.enums.ParaclinicalStatus;
import com.hpms.repository.consultation.EncounterDiagnosisRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderDetailRepository;
import com.hpms.repository.prescription.PrescriptionDetailRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

/** Gathers the medical summary of a visit for a transfer form. Runs inside the transaction of the caller. */
@Component
public class TransferClinicalSummaryReader {

    private final EncounterDiagnosisRepository encounterDiagnosisRepository;
    private final ParaclinicalOrderDetailRepository orderDetailRepository;
    private final PrescriptionRepository prescriptionRepository;
    private final PrescriptionDetailRepository prescriptionDetailRepository;

    public TransferClinicalSummaryReader(EncounterDiagnosisRepository encounterDiagnosisRepository,
                                         ParaclinicalOrderDetailRepository orderDetailRepository,
                                         PrescriptionRepository prescriptionRepository,
                                         PrescriptionDetailRepository prescriptionDetailRepository) {
        this.encounterDiagnosisRepository = encounterDiagnosisRepository;
        this.orderDetailRepository = orderDetailRepository;
        this.prescriptionRepository = prescriptionRepository;
        this.prescriptionDetailRepository = prescriptionDetailRepository;
    }

    /** The diagnosis a transfer relies on: the final one, or the preliminary one before that; {@code null} if none. */
    public static Icd10Diagnosis diagnosisOf(ClinicalEncounter encounter) {
        return encounter.getFinalDiagnosis() != null
                ? encounter.getFinalDiagnosis() : encounter.getPreliminaryDiagnosis();
    }

    /** The summary of the visit as it is now; the visit must have a diagnosis. */
    public TransferClinicalSummary read(ClinicalEncounter encounter) {
        String encounterId = encounter.getEncounterId();
        Icd10Diagnosis diagnosis = diagnosisOf(encounter);
        EncounterDiagnosisStage activeStage = encounter.getFinalDiagnosis() != null
                ? EncounterDiagnosisStage.FINAL : EncounterDiagnosisStage.PRELIMINARY;
        List<Diagnosis> secondaryDiagnoses = encounterDiagnosisRepository
                .findByEncounterIdAndStageWithDiagnosis(encounterId, activeStage.name()).stream()
                .filter(d -> !Boolean.TRUE.equals(d.getIsPrimary()))
                .map(EncounterDiagnosis::getDiagnosis)
                .filter(Objects::nonNull)
                .map(d -> new Diagnosis(d.getIcd10Code(), d.getDiseaseNameVi()))
                .toList();
        return new TransferClinicalSummary(
                encounter.getDepartment() == null ? null : encounter.getDepartment().getDepartmentName(),
                encounter.getExamDateTime(),
                encounter.getChiefComplaint(),
                encounter.getClinicalSymptoms(),
                new Diagnosis(diagnosis.getIcd10Code(), diagnosis.getDiseaseNameVi()),
                secondaryDiagnoses,
                resultsOf(encounterId),
                pendingServicesOf(encounterId),
                medicationsOf(encounterId));
    }

    private List<ServiceResult> resultsOf(String encounterId) {
        return orderDetailRepository
                .findResultsByEncounterIdAndStatus(encounterId, ParaclinicalStatus.COMPLETED.name()).stream()
                .map(line -> new ServiceResult(line.getService().getServiceName(), line.getQuantitativeResult(),
                        line.getQualitativeConclusion(), line.getCompletedTime()))
                .toList();
    }

    private List<PendingService> pendingServicesOf(String encounterId) {
        return orderDetailRepository
                .findByEncounterIdAndStatusNot(encounterId, ParaclinicalStatus.COMPLETED.name()).stream()
                .map(line -> new PendingService(line.getService().getServiceName(), line.getDetailStatus()))
                .toList();
    }

    /** Only issued prescriptions that no later one replaced: a draft was never given to the patient. */
    private List<MedicationLine> medicationsOf(String encounterId) {
        List<String> prescriptionIds = prescriptionRepository
                .findStandingByEncounterId(encounterId, ClinicalConstants.PRESCRIPTION_LOCKED).stream()
                .map(Prescription::getPrescriptionId)
                .toList();
        if (prescriptionIds.isEmpty()) {
            return List.of();
        }
        return prescriptionDetailRepository.findByPrescriptionIds(prescriptionIds).stream()
                .map(TransferClinicalSummaryReader::toMedicationLine)
                .toList();
    }

    private static MedicationLine toMedicationLine(PrescriptionDetail line) {
        Medication medication = line.getMedication();
        return new MedicationLine(medication.getCommercialName(), medication.getActiveIngredient(),
                medication.getDosageStrength(), line.getQuantity(), line.getAdministrationRoute(),
                line.getUsageFrequency(), line.getDosageInstructions(), line.getDurationDays());
    }
}
