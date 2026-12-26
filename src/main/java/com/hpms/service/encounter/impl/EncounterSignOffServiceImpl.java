package com.hpms.service.encounter.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.ClinicalConstants;
import com.hpms.dto.request.encounter.SignOffRequest;
import com.hpms.enums.EncounterDisposition;
import com.hpms.dto.response.encounter.SignedEncounterResponse;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.enums.EncounterStatus;
import com.hpms.enums.HospitalTransferStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.TransferErrorCode;
import com.hpms.mapper.EncounterMapper;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.repository.transfer.HospitalTransferRepository;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.encounter.EncounterRefusal;
import com.hpms.service.encounter.EncounterSignOffService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;

/**
 * Signs an encounter off and locks it. Only the part that must be atomic runs in a transaction: taking the encounter
 * row lock, checking what the sign-off depends on, writing the lock and its audit entry. Looking up who the caller is
 * and recording a refusal happen outside it, so a connection is held only while the lock is.
 *
 * <p>Isolation is READ COMMITTED, deliberately. The encounter row lock ({@code SELECT ... FOR UPDATE}) is the mutex:
 * a second sign-off waits for it and then sees the encounter completed. Each check after the lock is a new statement
 * and so sees what committed while the lock was awaited. Work cannot slip in between the checks and the write,
 * because the database refuses to add a prescription or paraclinical order to an encounter whose row is being locked
 * (they take the row FOR SHARE, which waits for this lock). A stronger level would only add serialization failures to
 * retry.
 */
@Service
public class EncounterSignOffServiceImpl implements EncounterSignOffService {

    private static final String REFUSAL_NOT_EXAMINING_DOCTOR = "NOT_EXAMINING_DOCTOR";
    private static final String REFUSAL_NOT_IN_PROGRESS = "NOT_IN_PROGRESS";
    private static final String REFUSAL_STALE_DIAGNOSIS = "STALE_DIAGNOSIS";

    private final ClinicalEncounterRepository encounterRepository;
    private final ParaclinicalOrderRepository orderRepository;
    private final PrescriptionRepository prescriptionRepository;
    private final HospitalTransferRepository transferRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final EncounterAccessPolicy accessPolicy;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public EncounterSignOffServiceImpl(ClinicalEncounterRepository encounterRepository,
                                       ParaclinicalOrderRepository orderRepository,
                                       PrescriptionRepository prescriptionRepository,
                                       HospitalTransferRepository transferRepository,
                                       MedicalStaffRepository medicalStaffRepository,
                                       EncounterAccessPolicy accessPolicy,
                                       AccountAuditRecorder audit,
                                       Clock clock,
                                       PlatformTransactionManager transactionManager) {
        this.encounterRepository = encounterRepository;
        this.orderRepository = orderRepository;
        this.prescriptionRepository = prescriptionRepository;
        this.transferRepository = transferRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.accessPolicy = accessPolicy;
        this.audit = audit;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public SignedEncounterResponse signOff(String encounterId, SignOffRequest request, String actorUserId) {
        String staffId = accessPolicy.staffIdOf(actorUserId).orElse(null);
        String conclusion = request == null ? null : request.treatmentConclusion();
        EncounterDisposition disposition = request == null ? null : request.disposition();
        String expectedFinalIcd10Code = request == null ? null : request.expectedFinalIcd10Code();
        try {
            return transaction.execute(status -> signOffUnderLock(
                    encounterId, conclusion, disposition, expectedFinalIcd10Code, actorUserId, staffId));
        } catch (EncounterRefusal refusal) {
            // the transaction is over and its lock released; the trace gets its own short transaction
            audit.recordRefusal(actorUserId, AuditConstants.ACTION_LOCK, AuditConstants.ENTITY_ENCOUNTER, encounterId,
                    AuditJson.object().put("reason", refusal.reason()).build());
            throw new AppException(refusal.error());
        }
    }

    private SignedEncounterResponse signOffUnderLock(String encounterId, String conclusion,
                                                      EncounterDisposition disposition,
                                                      String expectedFinalIcd10Code,
                                                      String actorUserId, String staffId) {
        ClinicalEncounter encounter = encounterRepository.findByIdForUpdate(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));

        if (!accessPolicy.maySignOff(staffId, encounter)) {
            throw new EncounterRefusal(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED, REFUSAL_NOT_EXAMINING_DOCTOR);
        }
        // the state machine: COMPLETED is reached from IN_PROGRESS only (from AWAITING_LAB the doctor first reads the
        // results, which puts the encounter back in IN_PROGRESS), and a locked encounter never moves again
        boolean mayComplete = !Boolean.TRUE.equals(encounter.getIsLocked())
                && EncounterStatus.of(encounter.getStatus())
                        .map(current -> current.canMoveTo(EncounterStatus.COMPLETED))
                        .orElse(false);
        if (!mayComplete) {
            throw new EncounterRefusal(ClinicalErrorCode.ENCOUNTER_NOT_IN_PROGRESS, REFUSAL_NOT_IN_PROGRESS);
        }

        requireNoTransfer(encounterId, disposition);
        requireComplete(encounter, conclusion);
        if (expectedFinalIcd10Code != null
                && !expectedFinalIcd10Code.equals(encounter.getFinalDiagnosis().getIcd10Code())) {
            throw new EncounterRefusal(ClinicalErrorCode.ENCOUNTER_STALE_DIAGNOSIS, REFUSAL_STALE_DIAGNOSIS);
        }
        requireNoOpenWork(encounterId);

        Instant now = clock.instant();
        encounter.setTreatmentConclusion(conclusion.strip());
        encounter.setDisposition(disposition == null ? null : disposition.name());
        encounter.setStatus(EncounterStatus.COMPLETED.name());
        encounter.setIsLocked(true);
        encounter.setCompletionTime(now);
        encounter.setLockedAt(now);
        encounter.setLockedBy(medicalStaffRepository.getReferenceById(staffId));

        // only states are recorded, never the clinical text: the audit trail must not become a second medical record;
        // it joins this transaction, so the lock and its trace are saved together or not at all
        audit.record(actorUserId, AuditConstants.ACTION_LOCK, AuditConstants.ENTITY_ENCOUNTER, encounterId,
                AuditJson.object()
                        .change("status", EncounterStatus.IN_PROGRESS.name(), EncounterStatus.COMPLETED.name())
                        .change("locked", "false", "true")
                        .build());
        return EncounterMapper.toSigned(encounter);
    }

    /** A transfer ends the visit through its form only, never by a sign-off, and a form in effect comes first. */
    private void requireNoTransfer(String encounterId, EncounterDisposition disposition) {
        if (disposition == EncounterDisposition.TRANSFER_OUT) {
            throw new AppException(TransferErrorCode.TRANSFER_FORM_REQUIRED);
        }
        if (transferRepository.existsByEncounterIdAndStatus(encounterId, HospitalTransferStatus.ISSUED.name())) {
            throw new AppException(TransferErrorCode.ISSUED_TRANSFER_PENDING);
        }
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
        // an encounter may have had several paraclinical orders: none may still wait for its results
        if (orderRepository.existsUnfinishedByEncounterId(encounterId)) {
            throw new AppException(ClinicalErrorCode.PARACLINICAL_NOT_COMPLETED);
        }
        if (prescriptionRepository.existsByEncounterAndStatus(encounterId, ClinicalConstants.PRESCRIPTION_DRAFT)) {
            throw new AppException(ClinicalErrorCode.PRESCRIPTION_DRAFT_PENDING);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
