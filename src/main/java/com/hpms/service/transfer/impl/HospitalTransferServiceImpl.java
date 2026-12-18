package com.hpms.service.transfer.impl;

import com.hpms.common.Idempotent;
import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.ClinicalConstants;
import com.hpms.constant.TransferConstants;
import com.hpms.dto.request.transfer.CancelTransferRequest;
import com.hpms.dto.request.transfer.SignTransferRequest;
import com.hpms.dto.request.transfer.SignTransferRequest.DestinationContact;
import com.hpms.dto.request.transfer.SignTransferRequest.Escort;
import com.hpms.dto.response.transfer.HospitalTransferResponse;
import com.hpms.dto.response.transfer.TransferDraftResponse;
import com.hpms.dto.response.transfer.TransferSummaryResponse;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.Patient;
import com.hpms.entity.transfer.HospitalTransfer;
import com.hpms.enums.EncounterStatus;
import com.hpms.enums.HospitalTransferStatus;
import com.hpms.enums.TransferReason;
import com.hpms.enums.TransferValidity;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.TransferErrorCode;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.transfer.HospitalTransferRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.Caller;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.transfer.HospitalTransferAssembler;
import com.hpms.service.transfer.HospitalTransferService;
import com.hpms.service.transfer.TransferAccessPolicy;
import com.hpms.service.transfer.TransferClinicalSummaryReader;
import com.hpms.util.AuditJson;
import com.hpms.util.SecretTokenUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Prepares, signs, reads and cancels transfer forms.
 *
 * <p><b>Locks.</b> Every change takes the row of the visit first ({@code SELECT ... FOR UPDATE}), then the form. The
 * sign-off, the admission and the 24-hour job take the same row, so a form is never signed for a visit that is being
 * closed, and no visit is closed over a form signed at the same moment.
 */
@Service
public class HospitalTransferServiceImpl implements HospitalTransferService {

    private static final Pattern IDEMPOTENCY_KEY_FORMAT = Pattern.compile(ClinicalConstants.IDEMPOTENCY_KEY_PATTERN);

    private final HospitalTransferRepository transferRepository;
    private final ClinicalEncounterRepository encounterRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final TransferAccessPolicy accessPolicy;
    private final TransferClinicalSummaryReader summaryReader;
    private final HospitalTransferAssembler assembler;
    private final CodeGenerator codeGenerator;
    private final ObjectMapper objectMapper;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public HospitalTransferServiceImpl(HospitalTransferRepository transferRepository,
                                       ClinicalEncounterRepository encounterRepository,
                                       MedicalStaffRepository medicalStaffRepository,
                                       TransferAccessPolicy accessPolicy,
                                       TransferClinicalSummaryReader summaryReader,
                                       HospitalTransferAssembler assembler,
                                       CodeGenerator codeGenerator,
                                       ObjectMapper objectMapper,
                                       AccountAuditRecorder audit,
                                       Clock clock,
                                       PlatformTransactionManager transactionManager) {
        this.transferRepository = transferRepository;
        this.encounterRepository = encounterRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.accessPolicy = accessPolicy;
        this.summaryReader = summaryReader;
        this.assembler = assembler;
        this.codeGenerator = codeGenerator;
        this.objectMapper = objectMapper;
        this.audit = audit;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    // ------------------------------------------------------------------
    // Reading
    // ------------------------------------------------------------------

    @Override
    public TransferDraftResponse prepare(Caller caller, String encounterId) {
        return transaction.execute(status -> {
            ClinicalEncounter encounter = findEncounter(encounterId);
            accessPolicy.requireDoctorOfEncounter(caller, encounter, ClinicalErrorCode.ENCOUNTER_NOT_FOUND);
            requireTransferable(encounter);
            TransferDraftResponse draft = new TransferDraftResponse(assembler.toPatient(encounter.getPatient()),
                    summaryReader.read(encounter));
            audit.record(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_HOSPITAL_TRANSFER,
                    encounterId, AuditJson.object().put("view", "draft").build());
            return draft;
        });
    }

    @Override
    public List<TransferSummaryResponse> list(Caller caller, String encounterId) {
        return transaction.execute(status -> {
            accessPolicy.requireDoctorOfEncounter(caller, findEncounter(encounterId),
                    ClinicalErrorCode.ENCOUNTER_NOT_FOUND);
            return transferRepository.findByEncounterIdOrderBySignedAtDescTransferIdDesc(encounterId).stream()
                    .map(HospitalTransferAssembler::toSummary)
                    .toList();
        });
    }

    @Override
    public HospitalTransferResponse view(Caller caller, String transferId) {
        return transaction.execute(status -> {
            HospitalTransfer transfer = transferRepository.findById(transferId)
                    .orElseThrow(() -> new AppException(TransferErrorCode.TRANSFER_NOT_FOUND));
            accessPolicy.requireDoctorOfEncounter(caller, findEncounter(transfer.getEncounterId()),
                    TransferErrorCode.TRANSFER_NOT_FOUND);
            HospitalTransferResponse detail = assembler.toDetail(transfer);
            // written in this transaction: a reading that cannot be recorded returns nothing
            audit.record(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_HOSPITAL_TRANSFER,
                    transferId, AuditJson.object().put("view", "form").build());
            return detail;
        });
    }

    // ------------------------------------------------------------------
    // Signing
    // ------------------------------------------------------------------

    @Override
    public Idempotent<TransferSummaryResponse> sign(Caller caller, String encounterId, SignTransferRequest request,
                                                    String idempotencyKey) {
        if (idempotencyKey == null || !IDEMPOTENCY_KEY_FORMAT.matcher(idempotencyKey).matches()) {
            throw new AppException(ClinicalErrorCode.IDEMPOTENCY_KEY_INVALID);
        }
        String fingerprint = SecretTokenUtil.sha256Hex(objectMapper.writeValueAsString(request));
        try {
            return transaction.execute(status -> signUnderLock(status, caller, encounterId, request, idempotencyKey,
                    fingerprint));
        } catch (AppException refusal) {
            TransferRefusals.record(audit, caller, AuditConstants.ACTION_ADD, encounterId, refusal);
            throw refusal;
        }
    }

    /** The part that must be atomic: the lock of the visit, the checks, the form and its trace. */
    private Idempotent<TransferSummaryResponse> signUnderLock(TransactionStatus status, Caller caller,
                                                              String encounterId, SignTransferRequest request,
                                                              String idempotencyKey, String fingerprint) {
        // The code comes first: drawing it clears the persistence context, which would detach anything loaded before.
        // A refused or repeated request rolls its number back with the transaction.
        String transferId = codeGenerator.next(TransferConstants.TRANSFER_CODE_PREFIX);
        ClinicalEncounter encounter = encounterRepository.findByIdForUpdate(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        String staffId = accessPolicy.requireDoctorOfEncounter(caller, encounter,
                ClinicalErrorCode.ENCOUNTER_NOT_FOUND);

        Optional<HospitalTransfer> earlier =
                transferRepository.findByEncounterIdAndIdempotencyKey(encounterId, idempotencyKey);
        if (earlier.isPresent()) {
            if (!fingerprint.equals(earlier.get().getRequestFingerprint())) {
                throw new AppException(TransferErrorCode.TRANSFER_KEY_REUSED);
            }
            status.setRollbackOnly();
            return Idempotent.replay(HospitalTransferAssembler.toSummary(earlier.get()));
        }

        requireTransferable(encounter);
        boolean insured = isInsured(encounter.getPatient());
        requireInsuranceNotice(request, insured);
        HospitalTransfer transfer = newTransfer(transferId, encounter, staffId, request, insured);
        transfer.setIdempotencyKey(idempotencyKey);
        transfer.setRequestFingerprint(fingerprint);
        transferRepository.saveAndFlush(transfer);

        // only codes and states are recorded, never the texts or the names on the form
        audit.record(caller.userId(), AuditConstants.ACTION_ADD, AuditConstants.ENTITY_HOSPITAL_TRANSFER, transferId,
                AuditJson.object()
                        .put("encounterId", encounterId)
                        .put("urgency", transfer.getUrgency())
                        .put("reason", transfer.getReason())
                        .change("status", null, transfer.getStatus())
                        .build());
        return Idempotent.fresh(HospitalTransferAssembler.toSummary(transfer));
    }

    /** The form as it is signed now, with the medical summary of this moment. */
    private HospitalTransfer newTransfer(String transferId, ClinicalEncounter encounter, String staffId,
                                         SignTransferRequest request, boolean insured) {
        Instant now = clock.instant();
        DestinationContact contact = request.destinationContact();
        Escort escort = request.escort();
        HospitalTransfer transfer = HospitalTransfer.builder()
                .transferId(transferId)
                .encounterId(encounter.getEncounterId())
                .patient(encounter.getPatient())
                .status(HospitalTransferStatus.ISSUED.name())
                .destinationName(request.destinationName())
                .destinationAddress(request.destinationAddress())
                .destinationContactName(contact == null ? null : contact.fullName())
                .destinationContactPhone(contact == null ? null : contact.phone())
                .urgency(request.urgency().name())
                .reason(request.reason().name())
                .consultationOpinion(request.consultationOpinion())
                .requestedBy(request.requestedBy())
                .insuranceNoticeConfirmed(Boolean.TRUE.equals(request.insuranceNoticeConfirmed()))
                .conditionAtTransfer(request.conditionAtTransfer())
                .treatmentPlan(request.treatmentPlan())
                .proceduresPerformed(request.proceduresPerformed())
                .transportMeans(request.transport().name())
                .escortName(escort == null ? null : escort.fullName())
                .escortTitle(escort == null ? null : escort.title().name())
                .escortQualification(escort == null ? null : escort.qualification())
                .explainedTo(request.explainedTo())
                .clinicalSummary(objectMapper.writeValueAsString(summaryReader.read(encounter)))
                .signedBy(medicalStaffRepository.getReferenceById(staffId))
                .signedAt(now)
                .build();
        if (insured) {
            TransferValidity validity = request.insuranceValidity() == null
                    ? TransferValidity.TEN_WORKING_DAYS : request.insuranceValidity();
            LocalDate signedOn = now.atZone(AccountConstants.HOSPITAL_ZONE).toLocalDate();
            transfer.setInsuranceValidity(validity.name());
            transfer.setValidUntil(validity.lastDayFrom(signedOn));
        }
        return transfer;
    }

    // ------------------------------------------------------------------
    // Cancelling
    // ------------------------------------------------------------------

    @Override
    public TransferSummaryResponse cancel(Caller caller, String transferId, CancelTransferRequest request) {
        try {
            return transaction.execute(status -> cancelUnderLock(caller, transferId, request));
        } catch (AppException refusal) {
            TransferRefusals.record(audit, caller, AuditConstants.ACTION_CANCEL, transferId, refusal);
            throw refusal;
        }
    }

    private TransferSummaryResponse cancelUnderLock(Caller caller, String transferId, CancelTransferRequest request) {
        ClinicalEncounter encounter = transferRepository.findEncounterIdById(transferId)
                .flatMap(encounterRepository::findByIdForUpdate)
                .orElseThrow(() -> new AppException(TransferErrorCode.TRANSFER_NOT_FOUND));
        String staffId = accessPolicy.requireDoctorOfEncounter(caller, encounter,
                TransferErrorCode.TRANSFER_NOT_FOUND);
        HospitalTransfer transfer = transferRepository.findByIdForUpdate(transferId)
                .filter(found -> HospitalTransferStatus.ISSUED.is(found.getStatus()))
                .orElseThrow(() -> new AppException(TransferErrorCode.TRANSFER_NOT_ISSUED));

        transfer.setStatus(HospitalTransferStatus.CANCELLED.name());
        transfer.setCancelReason(request.reason());
        transfer.setCancelledAt(clock.instant());
        transfer.setCancelledBy(medicalStaffRepository.getReferenceById(staffId));
        audit.record(caller.userId(), AuditConstants.ACTION_CANCEL, AuditConstants.ENTITY_HOSPITAL_TRANSFER,
                transferId, AuditJson.object()
                        .put("encounterId", encounter.getEncounterId())
                        .change("status", HospitalTransferStatus.ISSUED.name(),
                                HospitalTransferStatus.CANCELLED.name())
                        .build());
        return HospitalTransferAssembler.toSummary(transfer);
    }

    // ------------------------------------------------------------------
    // Rules
    // ------------------------------------------------------------------

    private ClinicalEncounter findEncounter(String encounterId) {
        return encounterRepository.findById(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
    }

    /** The visit must be under way, examined, and without another form in effect. */
    private void requireTransferable(ClinicalEncounter encounter) {
        if (!EncounterStatus.activeNames().contains(encounter.getStatus())
                || Boolean.TRUE.equals(encounter.getIsLocked())) {
            throw new AppException(TransferErrorCode.ENCOUNTER_NOT_TRANSFERABLE);
        }
        String symptoms = encounter.getClinicalSymptoms();
        if (symptoms == null || symptoms.isBlank()
                || TransferClinicalSummaryReader.diagnosisOf(encounter) == null) {
            throw new AppException(TransferErrorCode.EXAMINATION_INCOMPLETE);
        }
        transferRepository.findByEncounterIdAndStatus(encounter.getEncounterId(),
                HospitalTransferStatus.ISSUED.name()).ifPresent(issued -> {
                    throw new AppException(TransferErrorCode.ISSUED_TRANSFER_EXISTS,
                            "Đã có phiếu chuyển viện đang hiệu lực: " + issued.getTransferId() + ".");
                });
    }

    /** An insured patient who asks for the transfer must have been told what the insurance still covers. */
    private static void requireInsuranceNotice(SignTransferRequest request, boolean insured) {
        if (insured && request.reason() == TransferReason.PATIENT_REQUEST
                && !Boolean.TRUE.equals(request.insuranceNoticeConfirmed())) {
            throw new AppException(TransferErrorCode.INSURANCE_NOTICE_REQUIRED);
        }
    }

    private static boolean isInsured(Patient patient) {
        String insuranceNumber = patient.getHealthInsuranceNumber();
        return insuranceNumber != null && !insuranceNumber.isBlank();
    }
}
