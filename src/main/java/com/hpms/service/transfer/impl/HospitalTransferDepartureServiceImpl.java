package com.hpms.service.transfer.impl;

import com.hpms.common.Idempotent;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.TransferConstants;
import com.hpms.dto.request.transfer.ConfirmDepartureRequest;
import com.hpms.dto.response.transfer.TransferSummaryResponse;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.transfer.HospitalTransfer;
import com.hpms.enums.AcuityCategory;
import com.hpms.enums.EncounterDisposition;
import com.hpms.enums.EncounterStatus;
import com.hpms.enums.HospitalTransferStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.TransferErrorCode;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.transfer.HospitalTransferRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.prescription.DraftPrescriptionCanceller;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.transfer.HospitalTransferAssembler;
import com.hpms.service.transfer.HospitalTransferDepartureService;
import com.hpms.service.transfer.TransferAccessPolicy;
import com.hpms.util.AuditJson;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;

/**
 * Closes a visit because the patient left for another hospital. The visit is locked first, then the form, like every
 * change of a form; the form, the visit and the draft prescription change together or not at all.
 */
@Service
public class HospitalTransferDepartureServiceImpl implements HospitalTransferDepartureService {

    private final HospitalTransferRepository transferRepository;
    private final ClinicalEncounterRepository encounterRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final TransferAccessPolicy accessPolicy;
    private final DraftPrescriptionCanceller draftCanceller;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public HospitalTransferDepartureServiceImpl(HospitalTransferRepository transferRepository,
                                                ClinicalEncounterRepository encounterRepository,
                                                MedicalStaffRepository medicalStaffRepository,
                                                TransferAccessPolicy accessPolicy,
                                                DraftPrescriptionCanceller draftCanceller,
                                                AccountAuditRecorder audit,
                                                Clock clock,
                                                PlatformTransactionManager transactionManager) {
        this.transferRepository = transferRepository;
        this.encounterRepository = encounterRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.accessPolicy = accessPolicy;
        this.draftCanceller = draftCanceller;
        this.audit = audit;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public Idempotent<TransferSummaryResponse> confirm(Caller caller, String transferId,
                                                       ConfirmDepartureRequest request) {
        try {
            return transaction.execute(status -> confirmUnderLock(caller, transferId, request));
        } catch (AppException refusal) {
            TransferRefusals.record(audit, caller, AuditConstants.ACTION_UPDATE, transferId, refusal);
            throw refusal;
        }
    }

    /** The part that must be atomic: the locks, the checks, the closing and its trace. */
    private Idempotent<TransferSummaryResponse> confirmUnderLock(Caller caller, String transferId,
                                                                 ConfirmDepartureRequest request) {
        ClinicalEncounter encounter = transferRepository.findEncounterIdById(transferId)
                .flatMap(encounterRepository::findByIdForUpdate)
                .orElseThrow(() -> new AppException(TransferErrorCode.TRANSFER_NOT_FOUND));
        String staffId = accessPolicy.requireDoctorOfEncounter(caller, encounter,
                TransferErrorCode.TRANSFER_NOT_FOUND);
        HospitalTransfer transfer = transferRepository.findByIdForUpdate(transferId)
                .orElseThrow(() -> new AppException(TransferErrorCode.TRANSFER_NOT_FOUND));
        if (HospitalTransferStatus.DEPARTED.is(transfer.getStatus())) {
            return Idempotent.replay(HospitalTransferAssembler.toSummary(transfer));
        }
        if (!HospitalTransferStatus.ISSUED.is(transfer.getStatus())) {
            throw new AppException(TransferErrorCode.TRANSFER_NOT_ISSUED);
        }
        requireFinalCheck(transfer, request);

        Instant now = clock.instant();
        draftCanceller.cancelDraftOf(encounter.getEncounterId(), caller.userId(),
                TransferConstants.DRAFT_CANCEL_REASON, now);
        closeEncounter(caller, encounter, transfer, now);
        transfer.setStatus(HospitalTransferStatus.DEPARTED.name());
        transfer.setDepartedAt(now);
        transfer.setDepartureConfirmedBy(medicalStaffRepository.getReferenceById(staffId));
        transfer.setFinalCondition(request.finalCondition());
        transfer.setEquipmentConfirmed(request.equipmentConfirmed());
        audit.record(caller.userId(), AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_HOSPITAL_TRANSFER,
                transferId, AuditJson.object()
                        .put("encounterId", encounter.getEncounterId())
                        .change("status", HospitalTransferStatus.ISSUED.name(),
                                HospitalTransferStatus.DEPARTED.name())
                        .build());
        return Idempotent.fresh(HospitalTransferAssembler.toSummary(transfer));
    }

    /** An emergency does not leave without a last check of the patient and of the vehicle. */
    private static void requireFinalCheck(HospitalTransfer transfer, ConfirmDepartureRequest request) {
        boolean checked = request.finalCondition() != null && Boolean.TRUE.equals(request.equipmentConfirmed());
        if (AcuityCategory.EMERGENCY.is(transfer.getUrgency()) && !checked) {
            throw new AppException(TransferErrorCode.FINAL_CHECK_REQUIRED);
        }
    }

    /** Completes and locks the visit under the signature of the form, with its treatment plan as the conclusion. */
    private void closeEncounter(Caller caller, ClinicalEncounter encounter, HospitalTransfer transfer, Instant now) {
        String previousStatus = encounter.getStatus();
        encounter.setTreatmentConclusion(transfer.getTreatmentPlan());
        encounter.setDisposition(EncounterDisposition.TRANSFER_OUT.name());
        encounter.setStatus(EncounterStatus.COMPLETED.name());
        encounter.setIsLocked(true);
        encounter.setCompletionTime(now);
        encounter.setLockedAt(now);
        encounter.setLockedBy(transfer.getSignedBy());
        audit.record(caller.userId(), AuditConstants.ACTION_LOCK, AuditConstants.ENTITY_ENCOUNTER,
                encounter.getEncounterId(), AuditJson.object()
                        .change("status", previousStatus, EncounterStatus.COMPLETED.name())
                        .change("locked", "false", "true")
                        .build());
    }
}
