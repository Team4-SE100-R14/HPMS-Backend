package com.hpms.service.prescription.impl;

import com.hpms.common.Idempotent;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.ClinicalConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.constant.PrescriptionConstants;
import com.hpms.dto.request.prescription.LockPrescriptionRequest;
import com.hpms.dto.request.prescription.PrescriptionLineRequest;
import com.hpms.dto.request.prescription.ReplacePrescriptionRequest;
import com.hpms.dto.request.prescription.SavePrescriptionRequest;
import com.hpms.dto.response.prescription.PrescriptionResponse;
import com.hpms.dto.response.prescription.PrescriptionWorkspaceResponse;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.prescription.Medication;
import com.hpms.entity.prescription.MedicationSafetyCheck;
import com.hpms.entity.prescription.Prescription;
import com.hpms.entity.prescription.PrescriptionDetail;
import com.hpms.enums.AllergySeverity;
import com.hpms.enums.PrescriptionStatus;
import com.hpms.enums.SafetyDecision;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.exception.PrescriptionErrorCode;
import com.hpms.mapper.PrescriptionMapper;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.prescription.MedicationRepository;
import com.hpms.repository.prescription.MedicationSafetyCheckRepository;
import com.hpms.repository.prescription.PrescriptionDetailRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.prescription.PrescriptionService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import com.hpms.util.SecretTokenUtil;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Electronic prescription service implementation (UC-PRES-04.1). Every operation is a programmatic transaction
 * so that any refusal can be recorded in the audit log after transaction rollback and permanently retained.
 *
 * <p>Every write locks the visit's row first (pessimistic lock) before locking the prescription row, ensuring
 * deterministic ordering across saves, cancellations and examination sign-offs.
 *
 * <p><b>Safe retries.</b> A request that already succeeded can be sent again without doing anything twice. Creating a
 * draft and creating a replacement recognise a retry by the client's {@code Idempotency-Key}; cancelling and locking
 * recognise it from the state of the prescription; saving a draft changes nothing when the draft already holds what is
 * sent. A replay writes no audit entry and spends no code.
 */
@Service
public class PrescriptionServiceImpl implements PrescriptionService {

    private static final String CARD_PRESCRIPTION = "prescription";
    private static final int LINE_NUMBER_DIGITS = 4;
    private static final Pattern IDEMPOTENCY_KEY_FORMAT = Pattern.compile(ClinicalConstants.IDEMPOTENCY_KEY_PATTERN);
    /** Part of each request fingerprint, so that one key cannot stand for two different operations. */
    private static final String FINGERPRINT_CREATE = "CREATE";
    private static final String FINGERPRINT_REPLACE = "REPLACE";

    private final PrescriptionRepository prescriptionRepository;
    private final PrescriptionDetailRepository detailRepository;
    private final ClinicalEncounterRepository encounterRepository;
    private final MedicationRepository medicationRepository;
    private final MedicationSafetyCheckRepository safetyCheckRepository;
    private final EncounterAccessPolicy accessPolicy;
    private final CodeGenerator codeGenerator;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public PrescriptionServiceImpl(PrescriptionRepository prescriptionRepository,
                                   PrescriptionDetailRepository detailRepository,
                                   ClinicalEncounterRepository encounterRepository,
                                   MedicationRepository medicationRepository,
                                   MedicationSafetyCheckRepository safetyCheckRepository,
                                   EncounterAccessPolicy accessPolicy,
                                   CodeGenerator codeGenerator,
                                   AccountAuditRecorder audit,
                                   Clock clock,
                                   PlatformTransactionManager transactionManager) {
        this.prescriptionRepository = prescriptionRepository;
        this.detailRepository = detailRepository;
        this.encounterRepository = encounterRepository;
        this.medicationRepository = medicationRepository;
        this.safetyCheckRepository = safetyCheckRepository;
        this.accessPolicy = accessPolicy;
        this.codeGenerator = codeGenerator;
        this.audit = audit;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    // ------------------------------------------------------------------
    // Opening the workspace (UC-PRES-04.1.a)
    // ------------------------------------------------------------------

    @Override
    public PrescriptionWorkspaceResponse openWorkspace(Caller caller, String encounterId) {
        try {
            String staffId = staffIdOf(caller);
            return transaction.execute(status -> openWorkspaceInTransaction(caller, encounterId, staffId));
        } catch (AppException refusal) {
            recordRefusal(caller, AuditConstants.ACTION_VIEW, encounterId, refusal);
            throw refusal;
        }
    }

    private PrescriptionWorkspaceResponse openWorkspaceInTransaction(Caller caller, String encounterId, String staffId) {
        ClinicalEncounter encounter = encounterRepository.findById(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        if (!accessPolicy.mayReadExamination(staffId, encounter)
                && !accessPolicy.mayReadSignedExamination(staffId, encounter)) {
            throw new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }

        Prescription draft = prescriptionRepository
                .findByEncounter_EncounterIdAndStatus(encounterId, PrescriptionStatus.DRAFT.name()).orElse(null);
        Prescription effective = findEffectivePrescription(encounterId);

        List<Prescription> shownPrescriptions = new ArrayList<>();
        if (draft != null) {
            shownPrescriptions.add(draft);
        }
        if (effective != null) {
            shownPrescriptions.add(effective);
        }
        Map<String, List<PrescriptionDetail>> linesMap = linesByPrescription(shownPrescriptions);

        PrescriptionWorkspaceResponse workspace = new PrescriptionWorkspaceResponse(
                encounterId,
                accessPolicy.mayPrescribe(staffId, encounter),
                draft == null ? null : toResponse(draft, linesMap),
                effective == null ? null : toResponse(effective, linesMap)
        );

        audit.record(caller.userId(), AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_PRESCRIPTION, encounterId,
                AuditJson.object()
                        .put("card", CARD_PRESCRIPTION)
                        .put("hasDraft", draft != null)
                        .put("hasEffective", effective != null)
                        .build());
        return workspace;
    }

    // ------------------------------------------------------------------
    // The first save (UC-PRES-04.1.e)
    // ------------------------------------------------------------------

    @Override
    public Idempotent<PrescriptionResponse> createDraft(Caller caller, String encounterId,
                                                        SavePrescriptionRequest request, String idempotencyKey) {
        requireValidKey(idempotencyKey);
        String staffId = staffIdOf(caller);
        List<PrescriptionLineRequest> lineRequests = requireLines(request);
        String fingerprint = idempotencyKey == null ? null
                : fingerprintOfCreation(request.doctorInstructions(), lineRequests);
        // A retry is answered before anything is validated again: a medication withdrawn since the first request
        // must not turn the retry of a draft that was saved into a refusal.
        if (idempotencyKey != null) {
            try {
                Optional<Idempotent<PrescriptionResponse>> earlier = transaction.execute(status ->
                        replayOfKeyedRequest(staffId, encounterId, idempotencyKey, fingerprint));
                if (earlier.isPresent()) {
                    return earlier.get();
                }
            } catch (AppException refusal) {
                recordRefusal(caller, AuditConstants.ACTION_ADD, encounterId, refusal);
                throw refusal;
            }
        }
        Map<String, Medication> medicationMap = loadActiveMedications(lineRequests);
        try {
            return transaction.execute(status -> createDraftInTransaction(status, caller, encounterId, staffId,
                    request, lineRequests, medicationMap, idempotencyKey, fingerprint));
        } catch (DataIntegrityViolationException violation) {
            // A concurrent request created the draft first; the unique index refused this one.
            AppException refusal = refusalForUniqueViolation(violation);
            recordRefusal(caller, AuditConstants.ACTION_ADD, encounterId, refusal);
            throw refusal;
        } catch (AppException refusal) {
            recordRefusal(caller, AuditConstants.ACTION_ADD, encounterId, refusal);
            throw refusal;
        }
    }

    private Idempotent<PrescriptionResponse> createDraftInTransaction(TransactionStatus status, Caller caller,
                                                                      String encounterId, String staffId,
                                                                      SavePrescriptionRequest request,
                                                                      List<PrescriptionLineRequest> lineRequests,
                                                                      Map<String, Medication> medicationMap,
                                                                      String idempotencyKey, String fingerprint) {
        String generatedCode = codeGenerator.next(PrescriptionConstants.PRESCRIPTION_CODE_PREFIX);
        ClinicalEncounter encounter = encounterRepository.findByIdForUpdate(encounterId)
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));

        // The same request may have been running at the same time: the visit's row lock made this one wait for it,
        // so look again. The code drawn above must not be spent on a replay, hence the rollback.
        Optional<Idempotent<PrescriptionResponse>> earlier =
                replayOfKeyedRequest(staffId, encounterId, idempotencyKey, fingerprint);
        if (earlier.isPresent()) {
            status.setRollbackOnly();
            return earlier.get();
        }
        requirePrescribingAllowed(staffId, encounter);

        if (prescriptionRepository.findByEncounter_EncounterIdAndStatus(encounterId,
                PrescriptionStatus.DRAFT.name()).isPresent() || findEffectivePrescription(encounterId) != null) {
            throw new AppException(PrescriptionErrorCode.ENCOUNTER_ALREADY_HAS_PRESCRIPTION);
        }

        Instant now = clock.instant();
        Prescription prescription = prescriptionRepository.saveAndFlush(Prescription.builder()
                .prescriptionId(generatedCode)
                .prescriptionCode(generatedCode)
                .encounter(encounter)
                .doctor(encounter.getDoctor())
                .prescribedDateTime(now)
                .doctorInstructions(request.doctorInstructions())
                .status(PrescriptionStatus.DRAFT.name())
                .idempotencyKey(idempotencyKey)
                .requestFingerprint(fingerprint)
                .createdAt(now)
                .updatedAt(now)
                .build());

        List<PrescriptionDetail> savedDetails = new ArrayList<>();
        int lineNumber = 1;
        for (PrescriptionLineRequest lineRequest : lineRequests) {
            savedDetails.add(buildLine(prescription, lineNumber++, lineRequest, medicationMap.get(lineRequest.medicationId())));
        }
        detailRepository.saveAll(savedDetails);

        audit.record(caller.userId(), AuditConstants.ACTION_ADD, AuditConstants.ENTITY_PRESCRIPTION, generatedCode,
                AuditJson.object()
                        .put("encounterId", encounterId)
                        .put("lineCount", String.valueOf(savedDetails.size()))
                        .build());
        return Idempotent.fresh(PrescriptionMapper.toResponse(prescription, savedDetails));
    }

    // ------------------------------------------------------------------
    // Saving the draft again (UC-PRES-04.1.e)
    // ------------------------------------------------------------------

    @Override
    public PrescriptionResponse saveDraft(Caller caller, String prescriptionId, SavePrescriptionRequest request) {
        String staffId = staffIdOf(caller);
        List<PrescriptionLineRequest> lineRequests = requireLines(request);
        Map<String, Medication> medicationMap = loadActiveMedications(lineRequests);
        try {
            return transaction.execute(status ->
                    saveDraftInTransaction(caller, prescriptionId, staffId, request, lineRequests, medicationMap));
        } catch (AppException refusal) {
            recordRefusal(caller, AuditConstants.ACTION_UPDATE, prescriptionId, refusal);
            throw refusal;
        }
    }

    private PrescriptionResponse saveDraftInTransaction(Caller caller, String prescriptionId, String staffId,
                                                          SavePrescriptionRequest request,
                                                          List<PrescriptionLineRequest> lineRequests,
                                                          Map<String, Medication> medicationMap) {
        Prescription prescription = lockPrescriptionAndItsVisit(prescriptionId);
        ClinicalEncounter encounter = prescription.getEncounter();
        requireDoctorOf(staffId, encounter);
        requireDraft(prescription);
        requirePrescribingAllowed(staffId, encounter);

        Map<String, PrescriptionDetail> existingDetails = detailRepository.findByPrescriptionIds(List.of(prescriptionId))
                .stream().collect(Collectors.toMap(PrescriptionDetail::getDetailId, line -> line, (a, b) -> a,
                        LinkedHashMap::new));
        int nextNumber = nextLineNumber(existingDetails.keySet());

        int linesAdded = 0;
        int linesChanged = 0;
        Set<String> keptDetailIds = new HashSet<>();
        List<PrescriptionDetail> toInsert = new ArrayList<>();
        List<PrescriptionDetail> unlistedLines = linesNotListedIn(lineRequests, existingDetails.values());
        for (PrescriptionLineRequest lineRequest : lineRequests) {
            Medication medication = medicationMap.get(lineRequest.medicationId());
            if (lineRequest.detailId() == null) {
                // A line sent without an id that is already saved exactly as written is that saved line. This is what
                // a retried save looks like: the client never learnt the ids the first one assigned.
                Optional<PrescriptionDetail> alreadySaved = takeIdenticalLine(unlistedLines, lineRequest);
                if (alreadySaved.isPresent()) {
                    keptDetailIds.add(alreadySaved.get().getDetailId());
                    continue;
                }
                toInsert.add(buildLine(prescription, nextNumber++, lineRequest, medication));
                linesAdded++;
                continue;
            }
            PrescriptionDetail currentDetail = existingDetails.get(lineRequest.detailId());
            if (currentDetail == null || !keptDetailIds.add(lineRequest.detailId())) {
                throw new AppException(PrescriptionErrorCode.LINE_NOT_IN_PRESCRIPTION);
            }
            if (updateLineIfDifferent(currentDetail, lineRequest, medication)) {
                linesChanged++;
            }
        }
        List<PrescriptionDetail> toRemove = existingDetails.values().stream()
                .filter(line -> !keptDetailIds.contains(line.getDetailId())).toList();

        boolean instructionsChanged = !Objects.equals(request.doctorInstructions(), prescription.getDoctorInstructions());
        if (instructionsChanged) {
            prescription.setDoctorInstructions(request.doctorInstructions());
        }
        boolean anyChange = linesAdded > 0 || linesChanged > 0 || !toRemove.isEmpty() || instructionsChanged;
        if (anyChange) {
            detailRepository.deleteAll(toRemove);
            detailRepository.saveAll(toInsert);
            prescription.setUpdatedAt(clock.instant());
            audit.record(caller.userId(), AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_PRESCRIPTION,
                    prescriptionId, AuditJson.object()
                            .put("encounterId", encounter.getEncounterId())
                            .put("linesAdded", String.valueOf(linesAdded))
                            .put("linesChanged", String.valueOf(linesChanged))
                            .put("linesRemoved", String.valueOf(toRemove.size()))
                            .put("instructionsChanged", instructionsChanged)
                            .build());
        }

        List<PrescriptionDetail> currentLines = new ArrayList<>(existingDetails.values());
        currentLines.removeAll(toRemove);
        currentLines.addAll(toInsert);
        currentLines.sort(Comparator.comparing(PrescriptionDetail::getDetailId));
        return PrescriptionMapper.toResponse(prescription, currentLines);
    }

    // ------------------------------------------------------------------
    // Cancelling a draft (UC-PRES-04.1.f)
    // ------------------------------------------------------------------

    @Override
    public Idempotent<PrescriptionResponse> cancel(Caller caller, String prescriptionId) {
        String staffId = staffIdOf(caller);
        try {
            return transaction.execute(status -> cancelInTransaction(caller, prescriptionId, staffId));
        } catch (AppException refusal) {
            recordRefusal(caller, AuditConstants.ACTION_CANCEL, prescriptionId, refusal);
            throw refusal;
        }
    }

    private Idempotent<PrescriptionResponse> cancelInTransaction(Caller caller, String prescriptionId,
                                                                 String staffId) {
        Prescription prescription = lockPrescriptionAndItsVisit(prescriptionId);
        ClinicalEncounter encounter = prescription.getEncounter();
        requireDoctorOf(staffId, encounter);
        if (PrescriptionStatus.from(prescription.getStatus()).isCancelled()) {
            return Idempotent.replay(responseWithLines(prescription));
        }
        requireDraft(prescription);

        prescription.setStatus(PrescriptionStatus.CANCELLED.name());
        prescription.setUpdatedAt(clock.instant());
        prescription = prescriptionRepository.saveAndFlush(prescription);

        audit.record(caller.userId(), AuditConstants.ACTION_CANCEL, AuditConstants.ENTITY_PRESCRIPTION, prescriptionId,
                AuditJson.object()
                        .put("encounterId", encounter.getEncounterId())
                        .change("status", PrescriptionStatus.DRAFT.name(), PrescriptionStatus.CANCELLED.name())
                        .build());
        return Idempotent.fresh(responseWithLines(prescription));
    }

    @Override
    public Idempotent<PrescriptionResponse> lock(Caller caller, String prescriptionId,
                                                 LockPrescriptionRequest request) {
        String staffId = staffIdOf(caller);
        try {
            return transaction.execute(status -> lockInTransaction(caller, prescriptionId, staffId, request));
        } catch (AppException refusal) {
            recordRefusal(caller, AuditConstants.ACTION_LOCK, prescriptionId, refusal);
            throw refusal;
        }
    }

    private Idempotent<PrescriptionResponse> lockInTransaction(Caller caller, String prescriptionId, String staffId,
                                                               LockPrescriptionRequest request) {
        Prescription prescription = lockPrescriptionAndItsVisit(prescriptionId);
        ClinicalEncounter encounter = prescription.getEncounter();
        requireDoctorOf(staffId, encounter);
        // Checked before the state of the visit: a retry must still succeed after the visit moved on.
        if (PrescriptionStatus.from(prescription.getStatus()).isLocked()
                && isAlreadyLockedAsRequested(prescriptionId, request)) {
            return Idempotent.replay(responseWithLines(prescription));
        }
        requireDraft(prescription);
        requirePrescribingAllowed(staffId, encounter);

        List<PrescriptionDetail> lines = detailRepository.findByPrescriptionIds(List.of(prescriptionId));
        if (lines.isEmpty()) {
            throw new AppException(PrescriptionErrorCode.EMPTY_PRESCRIPTION);
        }

        MedicationSafetyCheck latestCheck = safetyCheckRepository.findLatestByPrescriptionId(prescriptionId)
                .orElseThrow(() -> new AppException(PrescriptionErrorCode.SAFETY_CHECK_NOT_FOUND));
        if (latestCheck.getEvaluationDateTime() == null
                || (prescription.getUpdatedAt() != null
                && latestCheck.getEvaluationDateTime().isBefore(prescription.getUpdatedAt()))) {
            throw new AppException(PrescriptionErrorCode.SAFETY_CHECK_NOT_FOUND);
        }

        SafetyDecision decision = SafetyDecision.from(latestCheck.getSystemDecision());
        if (decision.isBlocking()) {
            if (AllergySeverity.ANAPHYLAXIS.name().equalsIgnoreCase(latestCheck.getAllergySeverity())
                    || AllergySeverity.SEVERE.name().equalsIgnoreCase(latestCheck.getAllergySeverity())) {
                throw new AppException(PrescriptionErrorCode.DRUG_ALLERGY_CONTRAINDICATION);
            }
            throw new AppException(PrescriptionErrorCode.DRUG_INTERACTION_CONFLICT);
        }

        // The request is already trimmed (blank means none); the stored one may predate that rule.
        String existingJustification = latestCheck.getClinicalJustification();
        String requestJustification = request != null ? request.clinicalJustification() : null;
        String effectiveJustification = requestJustification != null
                ? requestJustification
                : (existingJustification != null ? existingJustification.strip() : null);

        String recordedCheckId = latestCheck.getCheckId();
        if (decision.isWarning()) {
            if (effectiveJustification == null || effectiveJustification.length() < PrescriptionConstants.JUSTIFICATION_MIN_LENGTH) {
                throw new AppException(PrescriptionErrorCode.JUSTIFICATION_REQUIRED);
            }
            if (requestJustification != null && !requestJustification.equals(existingJustification)) {
                // Draw the code before building anything: CodeGenerator clears the persistence context, which
                // detaches every entity loaded so far. Reload them afterwards (the row locks stay held, they belong
                // to the transaction) so that nothing used below is a detached proxy.
                String overrideCheckId = codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX);
                prescription = prescriptionRepository.findByIdForUpdate(prescriptionId)
                        .orElseThrow(() -> new AppException(PrescriptionErrorCode.PRESCRIPTION_NOT_FOUND));
                encounter = prescription.getEncounter();
                lines = detailRepository.findByPrescriptionIds(List.of(prescriptionId));

                MedicationSafetyCheck overrideSnapshot = MedicationSafetyCheck.builder()
                        .checkId(overrideCheckId)
                        .prescription(prescription)
                        .doctor(encounter.getDoctor())
                        .evaluationDateTime(clock.instant())
                        .allergyCheckResult(latestCheck.getAllergyCheckResult())
                        .allergySeverity(latestCheck.getAllergySeverity())
                        .ddiCheckResult(latestCheck.getDdiCheckResult())
                        .ddiSeverity(latestCheck.getDdiSeverity())
                        .warningListJson(latestCheck.getWarningListJson())
                        .systemDecision(latestCheck.getSystemDecision())
                        .clinicalJustification(effectiveJustification)
                        .interactionSource(latestCheck.getInteractionSource())
                        .build();
                safetyCheckRepository.saveAndFlush(overrideSnapshot);
                recordedCheckId = overrideSnapshot.getCheckId();
            }
        }

        Instant now = clock.instant();
        prescription.setStatus(PrescriptionStatus.LOCKED.name());
        // Stamp prescribedDateTime at lock time so overnight replacement drafts start their active course when locked (PT-01).
        prescription.setPrescribedDateTime(now);
        prescription.setUpdatedAt(now);
        prescription = prescriptionRepository.saveAndFlush(prescription);

        audit.record(caller.userId(), AuditConstants.ACTION_LOCK, AuditConstants.ENTITY_PRESCRIPTION, prescriptionId,
                AuditJson.object()
                        .put("encounterId", encounter.getEncounterId())
                        .change("status", PrescriptionStatus.DRAFT.name(), PrescriptionStatus.LOCKED.name())
                        .put("safetyCheckId", recordedCheckId)
                        .build());

        return Idempotent.fresh(PrescriptionMapper.toResponse(prescription, lines));
    }

    @Override
    public Idempotent<PrescriptionResponse> replace(Caller caller, String prescriptionId,
                                                    ReplacePrescriptionRequest request, String idempotencyKey) {
        requireValidKey(idempotencyKey);
        String staffId = staffIdOf(caller);
        try {
            return transaction.execute(status ->
                    replaceInTransaction(status, caller, prescriptionId, staffId, request, idempotencyKey));
        } catch (DataIntegrityViolationException violation) {
            // A concurrent request created a replacement or a draft first; the unique index refused this one.
            AppException refusal = refusalForUniqueViolation(violation);
            recordRefusal(caller, AuditConstants.ACTION_ADD, prescriptionId, refusal);
            throw refusal;
        } catch (AppException refusal) {
            recordRefusal(caller, AuditConstants.ACTION_ADD, prescriptionId, refusal);
            throw refusal;
        }
    }

    private Idempotent<PrescriptionResponse> replaceInTransaction(TransactionStatus status, Caller caller,
                                                                  String prescriptionId, String staffId,
                                                                  ReplacePrescriptionRequest request,
                                                                  String idempotencyKey) {
        String newPrescriptionCode = codeGenerator.next(PrescriptionConstants.PRESCRIPTION_CODE_PREFIX);
        Prescription parent = lockPrescriptionAndItsVisit(prescriptionId);
        ClinicalEncounter encounter = parent.getEncounter();
        requireDoctorOf(staffId, encounter);

        String fingerprint = idempotencyKey == null ? null
                : fingerprintOf(FINGERPRINT_REPLACE, prescriptionId, request.replacementReason().trim());
        Optional<Idempotent<PrescriptionResponse>> earlier =
                replayOfKeyedRequest(staffId, encounter.getEncounterId(), idempotencyKey, fingerprint);
        if (earlier.isPresent()) {
            // the code drawn above must not be spent on a request that creates nothing
            status.setRollbackOnly();
            return earlier.get();
        }
        requirePrescribingAllowed(staffId, encounter);

        PrescriptionStatus parentStatus = PrescriptionStatus.from(parent.getStatus());
        if (!parentStatus.isLocked()) {
            throw new AppException(PrescriptionErrorCode.PRESCRIPTION_NOT_LOCKED);
        }

        boolean hasActiveReplacement = prescriptionRepository
                .existsByParentPrescription_PrescriptionIdAndStatusNot(prescriptionId, PrescriptionStatus.CANCELLED.name());
        if (hasActiveReplacement) {
            throw new AppException(PrescriptionErrorCode.REPLACEMENT_ALREADY_EXISTS);
        }

        if (prescriptionRepository.findByEncounter_EncounterIdAndStatus(encounter.getEncounterId(),
                PrescriptionStatus.DRAFT.name()).isPresent()) {
            throw new AppException(PrescriptionErrorCode.ENCOUNTER_ALREADY_HAS_PRESCRIPTION);
        }

        Instant now = clock.instant();

        Prescription replacement = prescriptionRepository.saveAndFlush(Prescription.builder()
                .prescriptionId(newPrescriptionCode)
                .prescriptionCode(newPrescriptionCode)
                .encounter(encounter)
                .doctor(encounter.getDoctor())
                .prescribedDateTime(now)
                .doctorInstructions(parent.getDoctorInstructions())
                .status(PrescriptionStatus.DRAFT.name())
                .parentPrescription(parent)
                .replacementReason(request.replacementReason().trim())
                .idempotencyKey(idempotencyKey)
                .requestFingerprint(fingerprint)
                .createdAt(now)
                .updatedAt(now)
                .build());

        List<PrescriptionDetail> parentLines = detailRepository.findByPrescriptionIds(List.of(prescriptionId));
        List<PrescriptionDetail> copiedLines = new ArrayList<>();
        int lineNumber = 1;
        for (PrescriptionDetail parentLine : parentLines) {
            String detailId = PrescriptionConstants.DETAIL_ID_PREFIX + newPrescriptionCode + "-"
                    + String.format("%0" + LINE_NUMBER_DIGITS + "d", lineNumber++);
            copiedLines.add(PrescriptionDetail.builder()
                    .detailId(detailId)
                    .prescription(replacement)
                    .medication(parentLine.getMedication())
                    .quantity(parentLine.getQuantity())
                    .dosageInstructions(parentLine.getDosageInstructions())
                    .administrationRoute(parentLine.getAdministrationRoute())
                    .usageFrequency(parentLine.getUsageFrequency())
                    .durationDays(parentLine.getDurationDays())
                    .build());
        }
        detailRepository.saveAll(copiedLines);

        audit.record(caller.userId(), AuditConstants.ACTION_ADD, AuditConstants.ENTITY_PRESCRIPTION, newPrescriptionCode,
                AuditJson.object()
                        .put("encounterId", encounter.getEncounterId())
                        .put("parentPrescriptionId", prescriptionId)
                        .put("replacementReason", request.replacementReason().trim())
                        .change("status", null, PrescriptionStatus.DRAFT.name())
                        .build());

        return Idempotent.fresh(PrescriptionMapper.toResponse(replacement, copiedLines));
    }

    // ------------------------------------------------------------------
    // Rules shared by the writes
    // ------------------------------------------------------------------

    private Prescription lockPrescriptionAndItsVisit(String prescriptionId) {
        Prescription peek = prescriptionRepository.findById(prescriptionId)
                .orElseThrow(() -> new AppException(PrescriptionErrorCode.PRESCRIPTION_NOT_FOUND));
        encounterRepository.findByIdForUpdate(peek.getEncounter().getEncounterId())
                .orElseThrow(() -> new AppException(ClinicalErrorCode.ENCOUNTER_NOT_FOUND));
        return prescriptionRepository.findByIdForUpdate(prescriptionId)
                .orElseThrow(() -> new AppException(PrescriptionErrorCode.PRESCRIPTION_NOT_FOUND));
    }

    /**
     * The checks before an insert make the common case fail with a clear code, but two requests can pass them at
     * the same time; the partial unique indexes then refuse the second insert. That refusal is the same business
     * conflict, so it gets the same 409 code instead of an internal error. Any other violation is a real fault and
     * is rethrown unchanged.
     */
    private static AppException refusalForUniqueViolation(DataIntegrityViolationException violation) {
        if (violatesConstraint(violation, PrescriptionConstants.UNIQUE_DRAFT_PER_ENCOUNTER)) {
            return new AppException(PrescriptionErrorCode.ENCOUNTER_ALREADY_HAS_PRESCRIPTION);
        }
        if (violatesConstraint(violation, PrescriptionConstants.UNIQUE_PENDING_REPLACEMENT)) {
            return new AppException(PrescriptionErrorCode.REPLACEMENT_ALREADY_EXISTS);
        }
        throw violation;
    }

    /**
     * Whether the violation was raised by the named constraint. Hibernate reports the name when it can parse it;
     * otherwise the PostgreSQL message, which quotes the name, is searched along the cause chain.
     */
    private static boolean violatesConstraint(Throwable violation, String constraintName) {
        for (Throwable cause = violation; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException hibernateViolation
                    && constraintName.equalsIgnoreCase(hibernateViolation.getConstraintName())) {
                return true;
            }
            if (cause.getMessage() != null && cause.getMessage().contains(constraintName)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Safe retries
    // ------------------------------------------------------------------

    /** The key is optional; one that is sent must have the shape every idempotent operation of the system accepts. */
    private static void requireValidKey(String idempotencyKey) {
        if (idempotencyKey != null && !IDEMPOTENCY_KEY_FORMAT.matcher(idempotencyKey).matches()) {
            throw new AppException(ClinicalErrorCode.IDEMPOTENCY_KEY_INVALID);
        }
    }

    /**
     * The prescription an earlier request with this key created on the visit, as a replay; empty when there is no key
     * or it was not used yet. Only the doctor of the visit is answered, and a key already used for a different request
     * is refused. Must run inside a transaction.
     */
    private Optional<Idempotent<PrescriptionResponse>> replayOfKeyedRequest(String staffId, String encounterId,
                                                                            String idempotencyKey,
                                                                            String fingerprint) {
        if (idempotencyKey == null) {
            return Optional.empty();
        }
        return prescriptionRepository.findByEncounter_EncounterIdAndIdempotencyKey(encounterId, idempotencyKey)
                .map(earlier -> {
                    requireDoctorOf(staffId, earlier.getEncounter());
                    if (!fingerprint.equals(earlier.getRequestFingerprint())) {
                        throw new AppException(PrescriptionErrorCode.IDEMPOTENCY_KEY_REUSED);
                    }
                    return Idempotent.replay(responseWithLines(earlier));
                });
    }

    /**
     * Whether locking again asks for what already happened. Without a justification it always does. A justification
     * only matters when the closing safety check warned: then it must be the one recorded, because a different one
     * would be a new change to a prescription that is final.
     */
    private boolean isAlreadyLockedAsRequested(String prescriptionId, LockPrescriptionRequest request) {
        String requestJustification = request != null ? request.clinicalJustification() : null;
        if (requestJustification == null) {
            return true;
        }
        return safetyCheckRepository.findLatestByPrescriptionId(prescriptionId)
                .map(closingCheck -> !SafetyDecision.from(closingCheck.getSystemDecision()).isWarning()
                        || (closingCheck.getClinicalJustification() != null
                        && requestJustification.equals(closingCheck.getClinicalJustification().strip())))
                .orElse(false);
    }

    private static String fingerprintOfCreation(String doctorInstructions, List<PrescriptionLineRequest> lines) {
        List<Object> parts = new ArrayList<>();
        parts.add(FINGERPRINT_CREATE);
        parts.add(doctorInstructions);
        for (PrescriptionLineRequest line : lines) {
            Collections.addAll(parts, line.medicationId(), line.quantity(), line.dosageInstructions(),
                    line.administrationRoute(), line.usageFrequency(), line.durationDays());
        }
        return fingerprintOf(parts.toArray());
    }

    /** SHA-256 of the parts. Each is written with its length, so that no two lists of parts read the same. */
    private static String fingerprintOf(Object... parts) {
        StringBuilder content = new StringBuilder();
        for (Object part : parts) {
            if (part == null) {
                content.append('-');
            } else {
                String text = part.toString();
                content.append(text.length()).append(':').append(text);
            }
        }
        return SecretTokenUtil.sha256Hex(content.toString());
    }

    /** The saved lines the request does not name by id: this save removes them unless it sends one of them again. */
    private static List<PrescriptionDetail> linesNotListedIn(List<PrescriptionLineRequest> lineRequests,
                                                             Collection<PrescriptionDetail> savedLines) {
        Set<String> listedIds = lineRequests.stream().map(PrescriptionLineRequest::detailId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        return savedLines.stream().filter(line -> !listedIds.contains(line.getDetailId()))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    /** Removes and returns the first candidate that holds exactly what the request line says. */
    private static Optional<PrescriptionDetail> takeIdenticalLine(List<PrescriptionDetail> candidates,
                                                                  PrescriptionLineRequest lineRequest) {
        Optional<PrescriptionDetail> identical = candidates.stream()
                .filter(candidate -> holdsSameContent(candidate, lineRequest))
                .findFirst();
        identical.ifPresent(candidates::remove);
        return identical;
    }

    private static boolean holdsSameContent(PrescriptionDetail saved, PrescriptionLineRequest line) {
        return Objects.equals(saved.getMedication().getMedicationId(), line.medicationId())
                && Objects.equals(saved.getQuantity(), line.quantity())
                && Objects.equals(saved.getDosageInstructions(), line.dosageInstructions())
                && Objects.equals(saved.getAdministrationRoute(), line.administrationRoute())
                && Objects.equals(saved.getUsageFrequency(), line.usageFrequency())
                && Objects.equals(saved.getDurationDays(), line.durationDays());
    }

    private PrescriptionResponse responseWithLines(Prescription prescription) {
        return PrescriptionMapper.toResponse(prescription,
                detailRepository.findByPrescriptionIds(List.of(prescription.getPrescriptionId())));
    }

    private void requireDoctorOf(String staffId, ClinicalEncounter encounter) {
        if (!accessPolicy.isDoctorOfEncounter(staffId, encounter)) {
            throw new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }
    }

    private static void requireDraft(Prescription prescription) {
        PrescriptionStatus status = PrescriptionStatus.from(prescription.getStatus());
        if (status.isLocked()) {
            throw new AppException(PrescriptionErrorCode.PRESCRIPTION_LOCKED);
        }
        if (!status.isDraft()) {
            throw new AppException(PrescriptionErrorCode.PRESCRIPTION_NOT_DRAFT);
        }
    }

    private void requirePrescribingAllowed(String staffId, ClinicalEncounter encounter) {
        if (accessPolicy.mayPrescribe(staffId, encounter)) {
            return;
        }
        requireDoctorOf(staffId, encounter);
        if (Boolean.TRUE.equals(encounter.getIsLocked())) {
            throw new AppException(ClinicalErrorCode.ENCOUNTER_ALREADY_FINALIZED);
        }
        throw new AppException(ClinicalErrorCode.ENCOUNTER_NOT_IN_PROGRESS);
    }

    private static List<PrescriptionLineRequest> requireLines(SavePrescriptionRequest request) {
        if (request == null || request.lines() == null || request.lines().isEmpty()) {
            throw new AppException(PrescriptionErrorCode.EMPTY_PRESCRIPTION);
        }
        return request.lines();
    }

    private Map<String, Medication> loadActiveMedications(List<PrescriptionLineRequest> lines) {
        Set<String> medicationIds = lines.stream().map(PrescriptionLineRequest::medicationId).collect(Collectors.toSet());
        Map<String, Medication> foundMedications = medicationRepository.findAllById(medicationIds).stream()
                .collect(Collectors.toMap(Medication::getMedicationId, medication -> medication));
        for (String id : medicationIds) {
            Medication medication = foundMedications.get(id);
            if (medication == null || !Boolean.TRUE.equals(medication.getIsActive())) {
                throw new AppException(PrescriptionErrorCode.MEDICATION_UNAVAILABLE);
            }
        }
        return foundMedications;
    }

    private static PrescriptionDetail buildLine(Prescription prescription, int number, PrescriptionLineRequest line,
                                                Medication medication) {
        return PrescriptionDetail.builder()
                .detailId(PrescriptionConstants.DETAIL_ID_PREFIX + prescription.getPrescriptionId() + "-"
                        + String.format("%0" + LINE_NUMBER_DIGITS + "d", number))
                .prescription(prescription)
                .medication(medication)
                .quantity(line.quantity())
                .dosageInstructions(line.dosageInstructions())
                .administrationRoute(line.administrationRoute())
                .usageFrequency(line.usageFrequency())
                .durationDays(line.durationDays())
                .build();
    }

    private static boolean updateLineIfDifferent(PrescriptionDetail current, PrescriptionLineRequest line, Medication medication) {
        boolean changed = false;
        if (!Objects.equals(current.getMedication().getMedicationId(), medication.getMedicationId())) {
            current.setMedication(medication);
            changed = true;
        }
        if (!Objects.equals(current.getQuantity(), line.quantity())) {
            current.setQuantity(line.quantity());
            changed = true;
        }
        if (!Objects.equals(current.getDosageInstructions(), line.dosageInstructions())) {
            current.setDosageInstructions(line.dosageInstructions());
            changed = true;
        }
        if (!Objects.equals(current.getAdministrationRoute(), line.administrationRoute())) {
            current.setAdministrationRoute(line.administrationRoute());
            changed = true;
        }
        if (!Objects.equals(current.getUsageFrequency(), line.usageFrequency())) {
            current.setUsageFrequency(line.usageFrequency());
            changed = true;
        }
        if (!Objects.equals(current.getDurationDays(), line.durationDays())) {
            current.setDurationDays(line.durationDays());
            changed = true;
        }
        return changed;
    }

    private static int nextLineNumber(Collection<String> detailIds) {
        int highest = 0;
        for (String id : detailIds) {
            try {
                highest = Math.max(highest, Integer.parseInt(id.substring(id.length() - LINE_NUMBER_DIGITS)));
            } catch (RuntimeException notNumbered) {
                // Ignore unexpected formats
            }
        }
        return highest + 1;
    }

    private Prescription findEffectivePrescription(String encounterId) {
        List<Prescription> standing = prescriptionRepository
                .findStandingByEncounterId(encounterId, PrescriptionStatus.LOCKED.name());
        return standing.isEmpty() ? null : standing.get(standing.size() - 1);
    }

    private Map<String, List<PrescriptionDetail>> linesByPrescription(Collection<Prescription> prescriptions) {
        if (prescriptions.isEmpty()) {
            return Map.of();
        }
        List<String> ids = prescriptions.stream().map(Prescription::getPrescriptionId).toList();
        return detailRepository.findByPrescriptionIds(ids).stream()
                .collect(Collectors.groupingBy(line -> line.getPrescription().getPrescriptionId()));
    }

    private static PrescriptionResponse toResponse(Prescription prescription,
                                                   Map<String, List<PrescriptionDetail>> linesMap) {
        return PrescriptionMapper.toResponse(prescription,
                linesMap.getOrDefault(prescription.getPrescriptionId(), List.of()));
    }

    private String staffIdOf(Caller caller) {
        return accessPolicy.staffIdOf(caller.userId())
                .orElseThrow(() -> new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));
    }

    private void recordRefusal(Caller caller, String action, String target, AppException refusal) {
        audit.recordRefusal(caller.userId(), action, AuditConstants.ENTITY_PRESCRIPTION, fitAuditTargetLength(target),
                AuditJson.object().put("reason", refusal.getCode()).build());
    }

    private static String fitAuditTargetLength(String id) {
        return id.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                ? id.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : id;
    }
}
