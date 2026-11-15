package com.hpms.service.encounter.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.ClinicalConstants;
import com.hpms.dto.request.encounter.SignOffRequest;
import com.hpms.dto.response.encounter.SignedEncounterResponse;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.enums.EncounterStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.mapper.EncounterMapper;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.encounter.EncounterSignOffService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

@Service
public class EncounterSignOffServiceImpl implements EncounterSignOffService {

    private static final String REFUSAL_NOT_EXAMINING_DOCTOR = "NOT_EXAMINING_DOCTOR";
    private static final String REFUSAL_NOT_IN_PROGRESS = "NOT_IN_PROGRESS";

    private final ClinicalEncounterRepository encounterRepository;
    private final ParaclinicalOrderRepository orderRepository;
    private final PrescriptionRepository prescriptionRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final EncounterAccessPolicy accessPolicy;
    private final AccountAuditRecorder audit;
    private final Clock clock;

    public EncounterSignOffServiceImpl(ClinicalEncounterRepository encounterRepository,
                                       ParaclinicalOrderRepository orderRepository,
                                       PrescriptionRepository prescriptionRepository,
                                       MedicalStaffRepository medicalStaffRepository,
                                       EncounterAccessPolicy accessPolicy,
                                       AccountAuditRecorder audit,
                                       Clock clock) {
        this.encounterRepository = encounterRepository;
        this.orderRepository = orderRepository;
        this.prescriptionRepository = prescriptionRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.accessPolicy = accessPolicy;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    @Transactional
    public SignedEncounterResponse signOff(String encounterId, SignOffRequest request, String actorUserId) {
        // the row lock serialises two sign-offs: the second one finds the encounter completed
        ClinicalEncounter encounter = encounterRepository.findByIdForUpdate(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        String staffId = accessPolicy.staffIdOf(actorUserId).orElse(null);

        if (!accessPolicy.maySignOff(staffId, encounter)) {
            refuse(actorUserId, encounterId, REFUSAL_NOT_EXAMINING_DOCTOR, ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }
        if (!EncounterStatus.IN_PROGRESS.is(encounter.getStatus()) || Boolean.TRUE.equals(encounter.getIsLocked())) {
            refuse(actorUserId, encounterId, REFUSAL_NOT_IN_PROGRESS, ClinicalErrorCode.ENCOUNTER_NOT_IN_PROGRESS);
        }

        String conclusion = request == null ? null : request.treatmentConclusion();
        requireComplete(encounter, conclusion);
        requireNoOpenWork(encounterId);

        Instant now = clock.instant();
        encounter.setTreatmentConclusion(conclusion.strip());
        encounter.setStatus(EncounterStatus.COMPLETED.name());
        encounter.setIsLocked(true);
        encounter.setCompletionTime(now);
        encounter.setLockedAt(now);
        encounter.setLockedBy(medicalStaffRepository.getReferenceById(staffId));

        // only states are recorded, never the clinical text: the audit trail must not become a second medical record
        audit.record(actorUserId, AuditConstants.ACTION_LOCK, AuditConstants.ENTITY_ENCOUNTER, encounterId,
                AuditJson.object()
                        .change("status", EncounterStatus.IN_PROGRESS.name(), EncounterStatus.COMPLETED.name())
                        .change("locked", "false", "true")
                        .build());
        return EncounterMapper.toSigned(encounter);
    }

    private static void requireComplete(ClinicalEncounter encounter, String conclusion) {
        if (isBlank(encounter.getClinicalSymptoms())) {
            throw new AppException(ClinicalErrorCode.SYMPTOMS_REQUIRED);
        }
        if (encounter.getFinalDiagnosis() == null || isBlank(conclusion)) {
            throw new AppException(ClinicalErrorCode.DIAGNOSIS_REQUIRED);
        }
    }

    private void requireNoOpenWork(String encounterId) {
        boolean orderUnfinished = orderRepository.findOverallStatusByEncounterId(encounterId)
                .map(status -> !ClinicalConstants.PARACLINICAL_COMPLETED.equals(status))
                .orElse(false);
        if (orderUnfinished) {
            throw new AppException(ClinicalErrorCode.PARACLINICAL_NOT_COMPLETED);
        }
        if (prescriptionRepository.existsByEncounterAndStatus(encounterId, ClinicalConstants.PRESCRIPTION_DRAFT)) {
            throw new AppException(ClinicalErrorCode.PRESCRIPTION_DRAFT_PENDING);
        }
    }

    /** Keeps a trace of the refused attempt (its own transaction survives the rollback), then fails the request. */
    private void refuse(String actorUserId, String encounterId, String reason, ClinicalErrorCode error) {
        audit.recordRefusal(actorUserId, AuditConstants.ACTION_LOCK, AuditConstants.ENTITY_ENCOUNTER, encounterId,
                AuditJson.object().put("reason", reason).build());
        throw new AppException(error);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
