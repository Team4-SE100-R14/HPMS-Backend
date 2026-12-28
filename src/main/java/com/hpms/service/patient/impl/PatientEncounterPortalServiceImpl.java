package com.hpms.service.patient.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.ClinicalConstants;
import com.hpms.dto.response.patient.DiagnosisResponse;
import com.hpms.dto.response.patient.PatientEncounterDetailResponse;
import com.hpms.dto.response.patient.PatientEncounterSummaryResponse;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.EncounterDiagnosis;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.entity.paraclinical.MediaAttachment;
import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import com.hpms.entity.patient.Patient;
import com.hpms.entity.prescription.Medication;
import com.hpms.entity.prescription.Prescription;
import com.hpms.entity.prescription.PrescriptionDetail;
import com.hpms.enums.EncounterDiagnosisStage;
import com.hpms.enums.EncounterStatus;
import com.hpms.enums.ParaclinicalStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.EncounterDiagnosisRepository;
import com.hpms.repository.consultation.PatientEncounterRow;
import com.hpms.repository.paraclinical.MediaAttachmentRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderDetailRepository;
import com.hpms.repository.prescription.PrescriptionDetailRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.patient.PatientEncounterPortalService;
import com.hpms.service.patient.PortalPatientResolver;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class PatientEncounterPortalServiceImpl implements PatientEncounterPortalService {

    private static final Logger log = LoggerFactory.getLogger(PatientEncounterPortalServiceImpl.class);

    private static final String CARD_ENCOUNTERS = "encounters";
    private static final String CARD_ENCOUNTER = "encounter";

    private final PortalPatientResolver patients;
    private final ClinicalEncounterRepository encounterRepository;
    private final EncounterDiagnosisRepository encounterDiagnosisRepository;
    private final PrescriptionRepository prescriptionRepository;
    private final PrescriptionDetailRepository prescriptionDetailRepository;
    private final ParaclinicalOrderDetailRepository resultRepository;
    private final MediaAttachmentRepository attachmentRepository;
    private final AccountAuditRecorder audit;

    public PatientEncounterPortalServiceImpl(PortalPatientResolver patients,
                                             ClinicalEncounterRepository encounterRepository,
                                             EncounterDiagnosisRepository encounterDiagnosisRepository,
                                             PrescriptionRepository prescriptionRepository,
                                             PrescriptionDetailRepository prescriptionDetailRepository,
                                             ParaclinicalOrderDetailRepository resultRepository,
                                             MediaAttachmentRepository attachmentRepository,
                                             AccountAuditRecorder audit) {
        this.patients = patients;
        this.encounterRepository = encounterRepository;
        this.encounterDiagnosisRepository = encounterDiagnosisRepository;
        this.prescriptionRepository = prescriptionRepository;
        this.prescriptionDetailRepository = prescriptionDetailRepository;
        this.resultRepository = resultRepository;
        this.attachmentRepository = attachmentRepository;
        this.audit = audit;
    }

    /**
     * Not read-only on purpose: the audit entry is written in this transaction, and a read whose audit entry cannot
     * be saved must not return any data.
     */
    @Override
    @Transactional
    public Page<PatientEncounterSummaryResponse> listCompletedEncounters(String userId, String requestedPatientId,
            Pageable pageable) {
        Patient patient = patients.resolve(userId, requestedPatientId, CARD_ENCOUNTERS);

        Page<PatientEncounterSummaryResponse> page = encounterRepository
                .findPatientEncounters(patient.getPatientId(), EncounterStatus.COMPLETED.name(), pageable)
                .map(PatientEncounterPortalServiceImpl::toSummary);

        audit.record(userId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT_PORTAL, patient.getPatientId(),
                AuditJson.object()
                        .put("card", CARD_ENCOUNTERS)
                        .put("count", String.valueOf(page.getNumberOfElements()))
                        .build());
        return page;
    }

    /** Not read-only for the same reason as {@link #listCompletedEncounters}. */
    @Override
    @Transactional
    public PatientEncounterDetailResponse getCompletedEncounter(String userId, String requestedPatientId,
            String encounterId) {
        Patient patient = patients.resolve(userId, requestedPatientId, CARD_ENCOUNTER);

        ClinicalEncounter encounter = encounterRepository.findWithDoctorAndDiagnosisById(encounterId)
                .orElseThrow(() -> new AppException(PatientErrorCode.PORTAL_ENCOUNTER_NOT_FOUND));
        if (!patient.getPatientId().equals(encounter.getPatient().getPatientId())) {
            audit.recordRefusal(userId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT_PORTAL,
                    PortalPatientResolver.fitAuditTargetLength(encounterId),
                    AuditJson.object().put("card", CARD_ENCOUNTER).put("reason", "other_patient").build());
            log.warn("User ID: {} asked for a visit of another patient", userId);
            throw new AppException(PatientErrorCode.PORTAL_ENCOUNTER_NOT_FOUND);
        }
        if (!EncounterStatus.COMPLETED.is(encounter.getStatus())) {
            throw new AppException(PatientErrorCode.PORTAL_ENCOUNTER_NOT_FOUND);
        }

        List<Prescription> prescriptions = prescriptionRepository
                .findStandingByEncounterId(encounterId, ClinicalConstants.PRESCRIPTION_LOCKED);
        Map<String, List<PrescriptionDetail>> medicinesByPrescription = medicinesByPrescriptionId(prescriptions);
        List<PatientEncounterDetailResponse.ParaclinicalResult> results = completedResultsOf(encounterId);

        List<DiagnosisResponse> secondaryDiagnoses = encounterDiagnosisRepository
                .findByEncounterIdAndStageWithDiagnosis(encounterId, EncounterDiagnosisStage.FINAL.name()).stream()
                .filter(d -> !Boolean.TRUE.equals(d.getIsPrimary()))
                .map(EncounterDiagnosis::getDiagnosis)
                .map(PatientEncounterPortalServiceImpl::diagnosisOf)
                .filter(java.util.Objects::nonNull)
                .toList();

        PatientEncounterDetailResponse response = new PatientEncounterDetailResponse(
                encounter.getEncounterId(),
                hospitalDayOf(encounter.getStartedAt() != null ? encounter.getStartedAt() : encounter.getExamDateTime()),
                encounter.getCompletionTime(),
                EncounterStatus.reportedStatus(encounter.getStatus(), encounter.getClosureNote()), doctorOf(encounter),
                diagnosisOf(encounter.getFinalDiagnosis()),
                secondaryDiagnoses,
                encounter.getTreatmentConclusion(), joinedInstructionsOf(prescriptions),
                prescriptions.stream().map(prescription -> toPrescription(prescription,
                        medicinesByPrescription.getOrDefault(prescription.getPrescriptionId(), List.of()))).toList(),
                results);

        audit.record(userId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PATIENT_PORTAL, encounterId,
                AuditJson.object()
                        .put("card", CARD_ENCOUNTER)
                        .put("prescriptionCount", String.valueOf(response.prescriptions().size()))
                        .put("resultCount", String.valueOf(results.size()))
                        .build());
        return response;
    }

    private Map<String, List<PrescriptionDetail>> medicinesByPrescriptionId(List<Prescription> prescriptions) {
        if (prescriptions.isEmpty()) {
            return Map.of();
        }
        List<String> ids = prescriptions.stream().map(Prescription::getPrescriptionId).toList();
        return prescriptionDetailRepository.findByPrescriptionIds(ids).stream()
                .collect(Collectors.groupingBy(detail -> detail.getPrescription().getPrescriptionId(),
                        LinkedHashMap::new, Collectors.toList()));
    }

    private List<PatientEncounterDetailResponse.ParaclinicalResult> completedResultsOf(String encounterId) {
        List<ParaclinicalOrderDetail> details = resultRepository
                .findResultsByEncounterIdAndStatus(encounterId, ParaclinicalStatus.COMPLETED.name());
        if (details.isEmpty()) {
            return List.of();
        }
        Map<String, List<MediaAttachment>> filesByDetail = attachmentRepository
                .findByDetailIds(details.stream().map(ParaclinicalOrderDetail::getDetailId).toList()).stream()
                .collect(Collectors.groupingBy(file -> file.getOrderDetail().getDetailId()));
        return details.stream().map(detail -> new PatientEncounterDetailResponse.ParaclinicalResult(
                detail.getDetailId(), detail.getService().getServiceName(), detail.getServiceType(),
                detail.getCompletedTime(), detail.getQuantitativeResult(), detail.getQualitativeConclusion(),
                filesByDetail.getOrDefault(detail.getDetailId(), List.of()).stream()
                        .map(PatientEncounterPortalServiceImpl::toAttachment).toList())).toList();
    }

    /**
     * The instructions of the prescriptions that stand, one per line; {@code null} when there are none. Each is
     * written once even when several prescriptions carry the same words.
     */
    private static String joinedInstructionsOf(List<Prescription> prescriptions) {
        String instructions = prescriptions.stream()
                .map(Prescription::getDoctorInstructions)
                .filter(text -> text != null && !text.isBlank())
                .map(String::strip)
                .distinct()
                .collect(Collectors.joining("\n"));
        return instructions.isEmpty() ? null : instructions;
    }

    private static PatientEncounterDetailResponse.Doctor doctorOf(ClinicalEncounter encounter) {
        if (encounter.getDoctor() == null) {
            return null;
        }
        // Preserve the encounter's own department so reassigning a doctor does not mutate historical visits (PT-04).
        String department = encounter.getDepartment() != null
                ? encounter.getDepartment().getDepartmentName()
                : (encounter.getDoctor().getDepartment() == null
                        ? null : encounter.getDoctor().getDepartment().getDepartmentName());
        return new PatientEncounterDetailResponse.Doctor(encounter.getDoctor().getFullName(), department);
    }

    private static DiagnosisResponse diagnosisOf(Icd10Diagnosis diagnosis) {
        return diagnosis == null ? null : new DiagnosisResponse(diagnosis.getIcd10Code(), diagnosis.getDiseaseNameVi());
    }

    private static PatientEncounterDetailResponse.Prescription toPrescription(Prescription prescription,
                                                                              List<PrescriptionDetail> details) {
        return new PatientEncounterDetailResponse.Prescription(prescription.getPrescriptionCode(),
                prescription.getPrescribedDateTime(), details.stream().map(PatientEncounterPortalServiceImpl::toMedicine).toList());
    }

    private static PatientEncounterDetailResponse.Medicine toMedicine(PrescriptionDetail detail) {
        Medication medication = detail.getMedication();
        String route = detail.getAdministrationRoute() != null && !detail.getAdministrationRoute().isBlank()
                ? detail.getAdministrationRoute() : medication.getAdministrationRoute();
        return new PatientEncounterDetailResponse.Medicine(medication.getCommercialName(),
                medication.getActiveIngredient(), medication.getDosageStrength(), detail.getQuantity(),
                medication.getUnitOfMeasure(), detail.getUsageFrequency(), detail.getDosageInstructions(), route,
                detail.getDurationDays());
    }

    private static PatientEncounterDetailResponse.Attachment toAttachment(MediaAttachment file) {
        return new PatientEncounterDetailResponse.Attachment(file.getAttachmentId(), file.getOriginalFileName(),
                file.getMimeType(), file.getFileSizeBytes());
    }

    private static PatientEncounterSummaryResponse toSummary(PatientEncounterRow row) {
        DiagnosisResponse diagnosis = row.icd10Code() == null ? null
                : new DiagnosisResponse(row.icd10Code(), row.diseaseName());
        return new PatientEncounterSummaryResponse(row.encounterId(), hospitalDayOf(row.examDateTime()),
                EncounterStatus.reportedStatus(EncounterStatus.COMPLETED.name(), row.closureNote()), row.doctorName(), row.departmentName(), diagnosis);
    }

    private static LocalDate hospitalDayOf(java.time.Instant examDateTime) {
        return examDateTime.atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
    }
}
