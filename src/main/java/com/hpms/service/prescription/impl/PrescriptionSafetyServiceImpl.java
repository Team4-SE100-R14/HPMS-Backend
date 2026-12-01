package com.hpms.service.prescription.impl;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.constant.PrescriptionConstants;
import com.hpms.dto.request.prescription.SafetyCheckRequest;
import com.hpms.dto.response.prescription.SafetyCheckResponse;
import com.hpms.dto.response.prescription.SafetyCheckResponse.AllergyConflictItem;
import com.hpms.dto.response.prescription.SafetyCheckResponse.DdiConflictItem;
import com.hpms.dto.response.prescription.SafetyCheckResponse.SafetyWarningItem;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.prescription.DrugInteraction;
import com.hpms.entity.prescription.MedicationSafetyCheck;
import com.hpms.entity.prescription.Prescription;
import com.hpms.entity.prescription.PrescriptionDetail;
import com.hpms.enums.AllergySeverity;
import com.hpms.enums.DdiSeverity;
import com.hpms.enums.PrescriptionStatus;
import com.hpms.enums.SafetyCheckResult;
import com.hpms.enums.SafetyDecision;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.exception.EncounterErrorCode;
import com.hpms.exception.PrescriptionErrorCode;
import com.hpms.repository.patient.DrugAllergyHistoryRepository;
import com.hpms.repository.patient.DrugAllergyRow;
import com.hpms.repository.prescription.DrugInteractionRepository;
import com.hpms.repository.prescription.MedicationSafetyCheckRepository;
import com.hpms.repository.prescription.PrescriptionDetailRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.prescription.PrescriptionSafetyService;
import com.hpms.service.prescription.rxcheck.RxCheckClient;
import com.hpms.service.prescription.rxcheck.RxCheckInteractionResult;
import com.hpms.service.prescription.rxcheck.RxCheckLookup;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import com.hpms.util.VietnameseText;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Electronic prescription safety checking service implementation (UC-PRES-04.3,
 * 04.4, 04.5):
 * <ul>
 * <li>Executes patient drug allergy cross-referencing.</li>
 * <li>Executes drug-drug interaction detection via local PostgreSQL cache and
 * external RxCheck API.</li>
 * <li>Accumulates newly discovered interactions into the database matrix.</li>
 * <li>Persists append-only safety evaluation snapshots into
 * {@code medication_safety_check}.</li>
 * </ul>
 */
@Service
public class PrescriptionSafetyServiceImpl implements PrescriptionSafetyService {

    private static final Logger log = LoggerFactory.getLogger(PrescriptionSafetyServiceImpl.class);
    private static final String SOURCE_INTERNAL = "internal / cache";
    private static final String SOURCE_RXCHECK = "rxcheck / external";

    private final PrescriptionRepository prescriptionRepository;
    private final PrescriptionDetailRepository detailRepository;
    private final DrugAllergyHistoryRepository allergyRepository;
    private final DrugInteractionRepository interactionRepository;
    private final MedicationSafetyCheckRepository safetyCheckRepository;
    private final RxCheckClient rxCheckClient;
    private final EncounterAccessPolicy accessPolicy;
    private final CodeGenerator codeGenerator;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate readTransaction;
    private final TransactionTemplate writeTransaction;
    private final TransactionTemplate cacheTransaction;

    public PrescriptionSafetyServiceImpl(PrescriptionRepository prescriptionRepository,
            PrescriptionDetailRepository detailRepository,
            DrugAllergyHistoryRepository allergyRepository,
            DrugInteractionRepository interactionRepository,
            MedicationSafetyCheckRepository safetyCheckRepository,
            RxCheckClient rxCheckClient,
            EncounterAccessPolicy accessPolicy,
            CodeGenerator codeGenerator,
            AccountAuditRecorder audit,
            Clock clock,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager) {
        this.prescriptionRepository = prescriptionRepository;
        this.detailRepository = detailRepository;
        this.allergyRepository = allergyRepository;
        this.interactionRepository = interactionRepository;
        this.safetyCheckRepository = safetyCheckRepository;
        this.rxCheckClient = rxCheckClient;
        this.accessPolicy = accessPolicy;
        this.codeGenerator = codeGenerator;
        this.audit = audit;
        this.clock = clock;
        this.objectMapper = objectMapper;
        this.readTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction.setReadOnly(true);
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.cacheTransaction = new TransactionTemplate(transactionManager);
        this.cacheTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    private record IngredientPair(String drugA, String drugB) {}

    private record DiscoveredInteraction(String drugA, String drugB, String severity, String description) {}

    /**
     * Everything the evaluation learned from the database in step 1.
     *
     * @param draftVersion the {@code updated_at} of the draft whose lines were evaluated; step 4 only records the
     *                     result if the draft still has this version, so a result never outlives the lines it judged
     */
    private record LoadedSafetyContext(
            Instant draftVersion,
            List<AllergyConflictItem> allergyConflicts,
            List<DdiConflictItem> cachedDdiConflicts,
            List<IngredientPair> cacheMissPairs
    ) {}

    /**
     * Runs the safety check in four steps so that no database transaction stays open while RxCheck is called:
     * <ol>
     *   <li>read the draft lines, the patient's allergies and the local interaction cache (read-only transaction);</li>
     *   <li>ask RxCheck about the ingredient pairs the cache does not know (no transaction);</li>
     *   <li>cache what RxCheck found, each pair in its own transaction;</li>
     *   <li>lock the prescription row, make sure the draft was not saved again since step 1, and record the result.</li>
     * </ol>
     * Step 4 is what keeps a slow RxCheck call from approving a draft that the doctor changed in the meantime: the
     * draft save also locks this row and moves {@code updated_at}, so either the save waits for the result to be
     * recorded (and the newer {@code updated_at} then makes that result stale), or the result sees the new version
     * and is refused with {@code RX_016}.
     */
    @Override
    public SafetyCheckResponse evaluate(Caller caller, String prescriptionId, SafetyCheckRequest request) {
        try {
            String staffId = staffIdOf(caller);

            // 1. Read snapshot inputs and local DDI cache in a short read-only transaction.
            LoadedSafetyContext context = readTransaction.execute(status -> loadSafetyContext(staffId, prescriptionId));

            // 2. Query external RxCheck API outside any database transaction. A pair RxCheck could not answer for
            //    is kept apart: it is not a conflict, but it is not a verified "no interaction" either.
            List<DdiConflictItem> externalDdiConflicts = new ArrayList<>();
            List<DiscoveredInteraction> discoveredInteractions = new ArrayList<>();
            List<IngredientPair> unverifiedPairs = new ArrayList<>();
            for (IngredientPair pair : context.cacheMissPairs()) {
                RxCheckLookup lookup = rxCheckClient.checkInteraction(pair.drugA(), pair.drugB());
                // A client breaking its never-null contract is treated as the lookup failing, never as a pass.
                if (lookup == null || lookup.isUnavailable()) {
                    unverifiedPairs.add(pair);
                } else if (lookup.isInteractionFound()) {
                    RxCheckInteractionResult interactionResult = lookup.interaction();
                    String mappedSeverity = mapRxCheckSeverity(interactionResult.severity());
                    String description = buildInteractionDescription(pair.drugA(), pair.drugB(), interactionResult);
                    discoveredInteractions.add(new DiscoveredInteraction(pair.drugA(), pair.drugB(), mappedSeverity, description));
                    externalDdiConflicts.add(new DdiConflictItem(
                            pair.drugA(), pair.drugB(), mappedSeverity, description, SOURCE_RXCHECK));
                }
            }

            // 3. Cache newly discovered interactions in isolated transactions so a duplicate race cannot abort step 4.
            for (DiscoveredInteraction discovered : discoveredInteractions) {
                persistInteractionCache(discovered.drugA(), discovered.drugB(), discovered.severity(), discovered.description());
            }

            List<DdiConflictItem> ddiConflicts = new ArrayList<>(context.cachedDdiConflicts().size() + externalDdiConflicts.size());
            ddiConflicts.addAll(context.cachedDdiConflicts());
            ddiConflicts.addAll(externalDdiConflicts);

            // 4. Compute governing decision and persist append-only safety check snapshot, provided the draft is
            //    still the version that was evaluated.
            return writeTransaction.execute(status -> persistSafetyCheck(caller, staffId, prescriptionId, request,
                    context.draftVersion(), context.allergyConflicts(), ddiConflicts, unverifiedPairs));
        } catch (AppException refusal) {
            recordRefusal(caller, prescriptionId, refusal);
            throw refusal;
        }
    }

    private LoadedSafetyContext loadSafetyContext(String staffId, String prescriptionId) {
        Prescription prescription = requireEditablePrescription(staffId, findPrescription(prescriptionId));
        Instant draftVersion = prescription.getUpdatedAt();
        List<PrescriptionDetail> lines = detailRepository.findByPrescriptionIds(List.of(prescriptionId));
        if (lines.isEmpty()) {
            throw new AppException(PrescriptionErrorCode.EMPTY_PRESCRIPTION);
        }

        List<String> activeIngredients = extractUniqueActiveIngredients(lines);
        String patientId = prescription.getEncounter().getPatient().getPatientId();

        List<DrugAllergyRow> patientAllergies = allergyRepository.findActiveByPatientId(patientId);
        List<AllergyConflictItem> allergyConflicts = evaluateAllergies(activeIngredients, patientAllergies);

        List<DdiConflictItem> cachedDdiConflicts = new ArrayList<>();
        List<IngredientPair> cacheMissPairs = new ArrayList<>();
        for (int i = 0; i < activeIngredients.size(); i++) {
            for (int j = i + 1; j < activeIngredients.size(); j++) {
                String drugA = activeIngredients.get(i);
                String drugB = activeIngredients.get(j);
                Optional<DrugInteraction> cached = interactionRepository.findByPair(drugA, drugB);
                if (cached.isPresent()) {
                    DrugInteraction interaction = cached.get();
                    cachedDdiConflicts.add(new DdiConflictItem(
                            drugA,
                            drugB,
                            normalizeSeverity(interaction.getSeverity()),
                            interaction.getDescription(),
                            SOURCE_INTERNAL));
                } else {
                    cacheMissPairs.add(new IngredientPair(drugA, drugB));
                }
            }
        }

        return new LoadedSafetyContext(draftVersion, allergyConflicts, cachedDdiConflicts, cacheMissPairs);
    }

    /**
     * Records the safety check result. Runs inside the write transaction of step 4.
     *
     * @param evaluatedDraftVersion the {@code updated_at} the draft had when its lines were read in step 1
     * @param unverifiedPairs       ingredient pairs neither the cache nor RxCheck could answer for
     */
    private SafetyCheckResponse persistSafetyCheck(Caller caller, String staffId, String prescriptionId,
                                                   SafetyCheckRequest request,
                                                   Instant evaluatedDraftVersion,
                                                   List<AllergyConflictItem> allergyConflicts,
                                                   List<DdiConflictItem> ddiConflicts,
                                                   List<IngredientPair> unverifiedPairs) {
        // The code is drawn first: CodeGenerator clears the persistence context, which would detach anything
        // loaded before it.
        String checkId = codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX);

        // Lock the row the draft save also locks, then refuse to record a result for lines that changed since
        // step 1. Without the lock a save could slip in between this check and the insert below.
        Prescription prescription = requireEditablePrescription(staffId, findPrescriptionForUpdate(prescriptionId));
        if (!Objects.equals(prescription.getUpdatedAt(), evaluatedDraftVersion)) {
            log.info("Safety check of prescription {} discarded: the draft was saved while it was being evaluated",
                    prescriptionId);
            throw new AppException(PrescriptionErrorCode.SAFETY_CHECK_OUTDATED);
        }
        ClinicalEncounter encounter = prescription.getEncounter();

        AllergySeverity highestAllergySeverity = resolveHighestAllergySeverity(allergyConflicts);
        DdiSeverity highestDdiSeverity = resolveHighestDdiSeverity(ddiConflicts);

        boolean hasSevereAllergy = highestAllergySeverity == AllergySeverity.ANAPHYLAXIS
                || highestAllergySeverity == AllergySeverity.SEVERE;
        boolean hasSevereDdi = highestDdiSeverity == DdiSeverity.SEVERE;

        boolean hasModerateOrMildAllergy = highestAllergySeverity == AllergySeverity.MODERATE
                || highestAllergySeverity == AllergySeverity.MILD;
        boolean hasModerateDdi = highestDdiSeverity == DdiSeverity.MODERATE;

        SafetyDecision systemDecision;
        boolean canProceed;

        if (hasSevereAllergy || hasSevereDdi) {
            systemDecision = SafetyDecision.BLOCK;
            canProceed = false;
        } else if (hasModerateOrMildAllergy || hasModerateDdi) {
            systemDecision = SafetyDecision.WARNING;
            boolean isJustified = request != null
                    && request.clinicalJustification() != null
                    && request.clinicalJustification().length() >= PrescriptionConstants.JUSTIFICATION_MIN_LENGTH;
            canProceed = isJustified;
        } else {
            systemDecision = SafetyDecision.ALLOW;
            canProceed = true;
        }

        List<StoredSafetyWarning> storedWarnings = buildStoredWarnings(allergyConflicts, ddiConflicts, unverifiedPairs);
        List<SafetyWarningItem> warnings = toWarningItems(storedWarnings);
        String warningListJson = serializeWarnings(storedWarnings);

        Instant now = clock.instant();
        String clinicalJustification = request != null ? request.clinicalJustification() : null;

        MedicationSafetyCheck safetyCheck = MedicationSafetyCheck.builder()
                .checkId(checkId)
                .prescription(prescription)
                .doctor(encounter.getDoctor())
                .evaluationDateTime(now)
                .allergyCheckResult(allergyConflicts.isEmpty() ? SafetyCheckResult.PASSED.name()
                        : SafetyCheckResult.CONFLICT.name())
                .allergySeverity(highestAllergySeverity != null ? highestAllergySeverity.name() : null)
                .ddiCheckResult(resolveDdiCheckResult(ddiConflicts, unverifiedPairs).name())
                .ddiSeverity(highestDdiSeverity != null ? highestDdiSeverity.name() : null)
                .warningListJson(warningListJson)
                .systemDecision(systemDecision.name())
                .clinicalJustification(clinicalJustification)
                .interactionSource(ddiConflicts.stream().anyMatch(conflict -> SOURCE_RXCHECK.equals(conflict.source()))
                        ? SOURCE_RXCHECK
                        : SOURCE_INTERNAL)
                .build();

        safetyCheckRepository.save(safetyCheck);

        audit.record(caller.userId(), AuditConstants.ACTION_ADD, AuditConstants.ENTITY_SAFETY_CHECK, checkId,
                AuditJson.object()
                        .put("prescriptionId", prescriptionId)
                        .put("systemDecision", systemDecision.name())
                        .put("canProceed", canProceed)
                        .put("allergyConflictsCount", String.valueOf(allergyConflicts.size()))
                        .put("ddiConflictsCount", String.valueOf(ddiConflicts.size()))
                        .put("unverifiedPairsCount", String.valueOf(unverifiedPairs.size()))
                        .build());

        // Just recorded under the row lock for the current draft version, so it cannot be stale.
        return SafetyCheckResponse.from(safetyCheck, canProceed, false, warnings, allergyConflicts, ddiConflicts);
    }

    private Prescription findPrescription(String prescriptionId) {
        return prescriptionRepository.findById(prescriptionId)
                .orElseThrow(() -> new AppException(PrescriptionErrorCode.PRESCRIPTION_NOT_FOUND));
    }

    /** Loads the prescription and holds its row lock until the surrounding transaction ends. */
    private Prescription findPrescriptionForUpdate(String prescriptionId) {
        return prescriptionRepository.findByIdForUpdate(prescriptionId)
                .orElseThrow(() -> new AppException(PrescriptionErrorCode.PRESCRIPTION_NOT_FOUND));
    }

    /** Only the doctor of the encounter may check a prescription, and only while it is still a draft. */
    private Prescription requireEditablePrescription(String staffId, Prescription prescription) {
        if (!accessPolicy.isDoctorOfEncounter(staffId, prescription.getEncounter())) {
            throw new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }
        PrescriptionStatus status = PrescriptionStatus.from(prescription.getStatus());
        if (status.isLocked()) {
            throw new AppException(PrescriptionErrorCode.PRESCRIPTION_LOCKED);
        }
        if (!status.isDraft()) {
            throw new AppException(PrescriptionErrorCode.PRESCRIPTION_NOT_DRAFT);
        }
        return prescription;
    }

    private String staffIdOf(Caller caller) {
        return accessPolicy.staffIdOf(caller.userId())
                .orElseThrow(() -> new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));
    }

    private void recordRefusal(Caller caller, String prescriptionId, AppException refusal) {
        String target = prescriptionId.length() > PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH
                ? prescriptionId.substring(0, PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH) : prescriptionId;
        audit.recordRefusal(caller.userId(), AuditConstants.ACTION_ADD, AuditConstants.ENTITY_SAFETY_CHECK, target,
                AuditJson.object().put("reason", refusal.getCode()).build());
    }

    @Override
    @Transactional(readOnly = true)
    public SafetyCheckResponse getLatest(Caller caller, String prescriptionId) {
        String staffId = accessPolicy.staffIdOf(caller.userId())
                .orElseThrow(() -> new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));

        Prescription prescription = prescriptionRepository.findById(prescriptionId)
                .orElseThrow(() -> new AppException(PrescriptionErrorCode.PRESCRIPTION_NOT_FOUND));

        if (!accessPolicy.isDoctorOfEncounter(staffId, prescription.getEncounter())) {
            throw new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }

        MedicationSafetyCheck latest = safetyCheckRepository.findLatestByPrescriptionId(prescriptionId)
                .orElseThrow(() -> new AppException(PrescriptionErrorCode.SAFETY_CHECK_NOT_FOUND));

        // Rebuild the warning cards and the structured conflicts from the snapshot, as the evaluation returned them.
        List<StoredSafetyWarning> storedWarnings = deserializeWarnings(latest.getWarningListJson());
        List<AllergyConflictItem> allergyConflicts = storedWarnings.stream()
                .filter(StoredSafetyWarning::isAllergyConflict).map(StoredSafetyWarning::toAllergyConflict).toList();
        List<DdiConflictItem> ddiConflicts = storedWarnings.stream()
                .filter(StoredSafetyWarning::isInteractionConflict).map(StoredSafetyWarning::toDdiConflict).toList();

        // The same rule lock() applies: a check older than the latest draft save cannot be used to lock it, so the
        // screen must not offer to proceed on it either.
        boolean stale = isStaleForDraft(latest, prescription);
        SafetyDecision decision = SafetyDecision.from(latest.getSystemDecision());
        boolean hasJustification = latest.getClinicalJustification() != null
                && latest.getClinicalJustification().strip().length() >= PrescriptionConstants.JUSTIFICATION_MIN_LENGTH;
        boolean canProceed = !stale && decision.canProceed(hasJustification);

        return SafetyCheckResponse.from(latest, canProceed, stale, toWarningItems(storedWarnings),
                allergyConflicts, ddiConflicts);
    }

    /**
     * Whether the draft was saved after the check ran, so that the check judged lines that may no longer exist.
     * Only a draft can go stale: locking or cancelling also moves {@code updated_at}, but those prescriptions are
     * final and their last check is the one they were closed with.
     */
    private static boolean isStaleForDraft(MedicationSafetyCheck check, Prescription prescription) {
        if (!PrescriptionStatus.from(prescription.getStatus()).isDraft()) {
            return false;
        }
        Instant evaluatedAt = check.getEvaluationDateTime();
        Instant draftSavedAt = prescription.getUpdatedAt();
        return evaluatedAt == null || (draftSavedAt != null && evaluatedAt.isBefore(draftSavedAt));
    }

    // ------------------------------------------------------------------
    // Clinical Evaluation Helpers
    // ------------------------------------------------------------------

    private static List<String> extractUniqueActiveIngredients(List<PrescriptionDetail> lines) {
        Set<String> uniqueSet = new LinkedHashSet<>();
        for (PrescriptionDetail line : lines) {
            String ingredientField = line.getMedication().getActiveIngredient();
            if (ingredientField != null && !ingredientField.isBlank()) {
                String[] tokens = ingredientField.split("[,;+]");
                for (String token : tokens) {
                    String trimmed = token.strip();
                    if (!trimmed.isEmpty()) {
                        uniqueSet.add(trimmed);
                    }
                }
            }
        }
        return new ArrayList<>(uniqueSet);
    }

    private static List<AllergyConflictItem> evaluateAllergies(List<String> activeIngredients,
            List<DrugAllergyRow> patientAllergies) {
        List<AllergyConflictItem> conflicts = new ArrayList<>();
        if (patientAllergies.isEmpty()) {
            return conflicts;
        }

        for (String ingredient : activeIngredients) {
            String normalizedPrescriptionIngredient = VietnameseText.toSearchForm(ingredient);
            for (DrugAllergyRow allergy : patientAllergies) {
                String normalizedAllergy = VietnameseText.toSearchForm(allergy.activeIngredient());
                if (matchesAllergen(normalizedPrescriptionIngredient, normalizedAllergy)) {
                    String explanation = "Bệnh nhân có tiền sử dị ứng với hoạt chất %s (Mức độ: %s)".formatted(
                            ingredient, allergy.severity());
                    conflicts.add(new AllergyConflictItem(
                            ingredient,
                            allergy.severity(),
                            allergy.clinicalManifestation(),
                            explanation));
                }
            }
        }
        return conflicts;
    }

    private static boolean matchesAllergen(String drug, String allergen) {
        if (drug == null || allergen == null || drug.isEmpty() || allergen.isEmpty()) {
            return false;
        }
        return drug.equals(allergen) || drug.contains(allergen) || allergen.contains(drug);
    }

    private void persistInteractionCache(String drugA, String drugB, String severity, String description) {
        try {
            cacheTransaction.executeWithoutResult(status -> {
                if (interactionRepository.findByPair(drugA, drugB).isPresent()) {
                    return;
                }
                String interactionId = codeGenerator.next(PrescriptionConstants.INTERACTION_CODE_PREFIX);
                DrugInteraction entity = DrugInteraction.builder()
                        .interactionId(interactionId)
                        .ingredientA(drugA)
                        .ingredientB(drugB)
                        .severity(severity)
                        .description(description)
                        .build();
                interactionRepository.saveAndFlush(entity);
                log.info("Cached new drug interaction into database: {} + {} [{}]", drugA, drugB, severity);
            });
        } catch (Exception exception) {
            log.warn("Failed to cache drug interaction {} + {}: {}", drugA, drugB, exception.getMessage());
        }
    }

    private static String mapRxCheckSeverity(String externalSeverity) {
        if (externalSeverity == null) {
            return DdiSeverity.MODERATE.name();
        }
        String lower = externalSeverity.toLowerCase(Locale.ROOT);
        if (lower.contains("major") || lower.contains("severe") || lower.contains("contraindicated")) {
            return DdiSeverity.SEVERE.name();
        }
        if (lower.contains("moderate")) {
            return DdiSeverity.MODERATE.name();
        }
        return DdiSeverity.MILD.name();
    }

    private static String normalizeSeverity(String severity) {
        return DdiSeverity.from(severity).name();
    }

    private static String buildInteractionDescription(String drugA, String drugB,
            RxCheckInteractionResult result) {
        if (result.clinicalSignificance() != null && !result.clinicalSignificance().isBlank()) {
            return result.clinicalSignificance();
        }
        if (result.mechanism() != null && !result.mechanism().isBlank()) {
            return result.mechanism();
        }
        return "Phát hiện tương tác thuốc giữa %s và %s từ cơ sở dữ liệu RxCheck.".formatted(drugA, drugB);
    }

    private static AllergySeverity resolveHighestAllergySeverity(List<AllergyConflictItem> conflicts) {
        if (conflicts.isEmpty()) {
            return null;
        }
        AllergySeverity highest = null;
        int lowestRank = Integer.MAX_VALUE;
        for (AllergyConflictItem item : conflicts) {
            int rank = AllergySeverity.rankOf(item.severity());
            if (rank < lowestRank) {
                lowestRank = rank;
                for (AllergySeverity s : AllergySeverity.values()) {
                    if (s.name().equalsIgnoreCase(item.severity())) {
                        highest = s;
                        break;
                    }
                }
            }
        }
        return highest;
    }

    private static DdiSeverity resolveHighestDdiSeverity(List<DdiConflictItem> conflicts) {
        if (conflicts.isEmpty()) {
            return null;
        }
        DdiSeverity highest = null;
        int lowestRank = Integer.MAX_VALUE;
        for (DdiConflictItem item : conflicts) {
            DdiSeverity severity = DdiSeverity.from(item.severity());
            if (severity != null && severity.rank() < lowestRank) {
                lowestRank = severity.rank();
                highest = severity;
            }
        }
        return highest;
    }

    /**
     * A conflict outranks an unverified pair: the interaction check already found something to act on. Without a
     * conflict, a single unverified pair is enough to keep the result from reading as a verified pass.
     */
    private static SafetyCheckResult resolveDdiCheckResult(List<DdiConflictItem> ddiConflicts,
            List<IngredientPair> unverifiedPairs) {
        if (!ddiConflicts.isEmpty()) {
            return SafetyCheckResult.CONFLICT;
        }
        return unverifiedPairs.isEmpty() ? SafetyCheckResult.PASSED : SafetyCheckResult.UNVERIFIED;
    }

    /** One snapshot entry per finding: the allergies, then the interactions, then the pairs left unverified. */
    private static List<StoredSafetyWarning> buildStoredWarnings(List<AllergyConflictItem> allergyConflicts,
            List<DdiConflictItem> ddiConflicts, List<IngredientPair> unverifiedPairs) {
        List<StoredSafetyWarning> warnings =
                new ArrayList<>(allergyConflicts.size() + ddiConflicts.size() + unverifiedPairs.size());
        for (AllergyConflictItem allergy : allergyConflicts) {
            warnings.add(StoredSafetyWarning.ofAllergy(allergy));
        }
        for (DdiConflictItem ddi : ddiConflicts) {
            warnings.add(StoredSafetyWarning.ofInteraction(ddi));
        }
        for (IngredientPair pair : unverifiedPairs) {
            warnings.add(StoredSafetyWarning.ofUnverifiedInteraction(pair.drugA(), pair.drugB()));
        }
        return warnings;
    }

    private static List<SafetyWarningItem> toWarningItems(List<StoredSafetyWarning> storedWarnings) {
        return storedWarnings.stream().map(StoredSafetyWarning::toWarningItem).toList();
    }

    private String serializeWarnings(List<StoredSafetyWarning> warnings) {
        try {
            return objectMapper.writeValueAsString(warnings);
        } catch (JacksonException exception) {
            log.error("Failed to serialize medication safety warnings to JSON", exception);
            return "[]";
        }
    }

    private List<StoredSafetyWarning> deserializeWarnings(String json) {
        if (json == null || json.isBlank() || "[]".equals(json.trim())) {
            return Collections.emptyList();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<StoredSafetyWarning>>() {
            });
        } catch (JacksonException exception) {
            log.warn("Failed to parse safety warnings JSON: {}", exception.getMessage());
            return Collections.emptyList();
        }
    }
}
