package com.hpms.service.prescription.impl;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.ClinicalConstants;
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
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import com.hpms.util.VietnameseText;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Electronic prescription safety checking service implementation (UC-PRES-04.3, 04.4, 04.5):
 * <ul>
 *   <li>Executes patient drug allergy cross-referencing.</li>
 *   <li>Executes drug-drug interaction detection via local PostgreSQL cache and external RxCheck API.</li>
 *   <li>Accumulates newly discovered interactions into the database matrix.</li>
 *   <li>Persists append-only safety evaluation snapshots into {@code medication_safety_check}.</li>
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
                                         ObjectMapper objectMapper) {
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
    }

    @Override
    @Transactional
    public SafetyCheckResponse evaluate(Caller caller, String prescriptionId, SafetyCheckRequest request) {
        String staffId = accessPolicy.staffIdOf(caller.userId())
                .orElseThrow(() -> new AppException(EncounterErrorCode.DOCTOR_PROFILE_MISSING));

        Prescription prescription = prescriptionRepository.findById(prescriptionId)
                .orElseThrow(() -> new AppException(PrescriptionErrorCode.PRESCRIPTION_NOT_FOUND));
        ClinicalEncounter encounter = prescription.getEncounter();

        if (!accessPolicy.isDoctorOfEncounter(staffId, encounter)) {
            throw new AppException(ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        }
        if (ClinicalConstants.PRESCRIPTION_LOCKED.equals(prescription.getStatus())) {
            throw new AppException(PrescriptionErrorCode.PRESCRIPTION_LOCKED);
        }
        if (!ClinicalConstants.PRESCRIPTION_DRAFT.equals(prescription.getStatus())) {
            throw new AppException(PrescriptionErrorCode.PRESCRIPTION_NOT_DRAFT);
        }

        List<PrescriptionDetail> lines = detailRepository.findByPrescriptionIds(List.of(prescriptionId));
        if (lines.isEmpty()) {
            throw new AppException(PrescriptionErrorCode.EMPTY_PRESCRIPTION);
        }

        List<String> activeIngredients = extractUniqueActiveIngredients(lines);
        String patientId = encounter.getPatient().getPatientId();

        // 1. Patient Drug Allergy Cross-Check (UC-PRES-04.3)
        List<DrugAllergyRow> patientAllergies = allergyRepository.findActiveByPatientId(patientId);
        List<AllergyConflictItem> allergyConflicts = evaluateAllergies(activeIngredients, patientAllergies);

        // 2. Drug-Drug Interaction Evaluation (UC-PRES-04.4)
        List<DdiConflictItem> ddiConflicts = evaluateInteractions(activeIngredients);

        // 3. Determine Highest Severities and System Decision (UC-PRES-04.5)
        String highestAllergySeverity = resolveHighestAllergySeverity(allergyConflicts);
        String highestDdiSeverity = resolveHighestDdiSeverity(ddiConflicts);

        boolean hasSevereAllergy = isSevereAllergy(highestAllergySeverity);
        boolean hasSevereDdi = PrescriptionConstants.SEVERITY_SEVERE.equalsIgnoreCase(highestDdiSeverity);

        boolean hasModerateAllergy = isModerateAllergy(highestAllergySeverity);
        boolean hasModerateDdi = PrescriptionConstants.SEVERITY_MODERATE.equalsIgnoreCase(highestDdiSeverity);

        String systemDecision;
        boolean canProceed;

        if (hasSevereAllergy || hasSevereDdi) {
            systemDecision = PrescriptionConstants.DECISION_BLOCK;
            canProceed = false;
        } else if (hasModerateAllergy || hasModerateDdi) {
            systemDecision = PrescriptionConstants.DECISION_WARNING;
            boolean isJustified = request != null
                    && request.clinicalJustification() != null
                    && request.clinicalJustification().length() >= PrescriptionConstants.JUSTIFICATION_MIN_LENGTH;
            canProceed = isJustified;
        } else {
            systemDecision = PrescriptionConstants.DECISION_ALLOW;
            canProceed = true;
        }

        // 4. Construct Warning Cards for Display
        List<SafetyWarningItem> warnings = buildWarningList(allergyConflicts, ddiConflicts);
        String warningListJson = serializeWarnings(warnings);

        // 5. Persist Append-Only Snapshot
        Instant now = clock.instant();
        String checkId = codeGenerator.next(PrescriptionConstants.SAFETY_CHECK_CODE_PREFIX);
        String clinicalJustification = request != null ? request.clinicalJustification() : null;

        MedicationSafetyCheck safetyCheck = MedicationSafetyCheck.builder()
                .checkId(checkId)
                .prescription(prescription)
                .doctor(encounter.getDoctor())
                .evaluationDateTime(now)
                .allergyCheckResult(allergyConflicts.isEmpty() ? PrescriptionConstants.RESULT_PASSED : PrescriptionConstants.RESULT_CONFLICT)
                .allergySeverity(highestAllergySeverity)
                .ddiCheckResult(ddiConflicts.isEmpty() ? PrescriptionConstants.RESULT_PASSED : PrescriptionConstants.RESULT_CONFLICT)
                .ddiSeverity(highestDdiSeverity)
                .warningListJson(warningListJson)
                .systemDecision(systemDecision)
                .clinicalJustification(clinicalJustification)
                .interactionSource(ddiConflicts.stream().anyMatch(conflict -> SOURCE_RXCHECK.equals(conflict.source())) ? SOURCE_RXCHECK : SOURCE_INTERNAL)
                .build();

        safetyCheckRepository.save(safetyCheck);

        // 6. Audit Recording
        audit.record(caller.userId(), AuditConstants.ACTION_ADD, AuditConstants.ENTITY_SAFETY_CHECK, checkId,
                AuditJson.object()
                        .put("prescriptionId", prescriptionId)
                        .put("systemDecision", systemDecision)
                        .put("canProceed", canProceed)
                        .put("allergyConflictsCount", String.valueOf(allergyConflicts.size()))
                        .put("ddiConflictsCount", String.valueOf(ddiConflicts.size()))
                        .build());

        return SafetyCheckResponse.from(safetyCheck, canProceed, warnings, allergyConflicts, ddiConflicts);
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

        List<SafetyWarningItem> warnings = deserializeWarnings(latest.getWarningListJson());
        boolean canProceed = PrescriptionConstants.DECISION_ALLOW.equals(latest.getSystemDecision())
                || (PrescriptionConstants.DECISION_WARNING.equals(latest.getSystemDecision())
                && latest.getClinicalJustification() != null
                && latest.getClinicalJustification().length() >= PrescriptionConstants.JUSTIFICATION_MIN_LENGTH);

        return SafetyCheckResponse.from(latest, canProceed, warnings, Collections.emptyList(), Collections.emptyList());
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
                            explanation
                    ));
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

    private List<DdiConflictItem> evaluateInteractions(List<String> activeIngredients) {
        List<DdiConflictItem> conflicts = new ArrayList<>();
        if (activeIngredients.size() < 2) {
            return conflicts;
        }

        for (int i = 0; i < activeIngredients.size(); i++) {
            for (int j = i + 1; j < activeIngredients.size(); j++) {
                String drugA = activeIngredients.get(i);
                String drugB = activeIngredients.get(j);

                // 1. Look up PostgreSQL Cache Matrix first
                Optional<DrugInteraction> cached = interactionRepository.findByPair(drugA, drugB);
                if (cached.isPresent()) {
                    DrugInteraction interaction = cached.get();
                    conflicts.add(new DdiConflictItem(
                            drugA,
                            drugB,
                            normalizeSeverity(interaction.getSeverity()),
                            interaction.getDescription(),
                            SOURCE_INTERNAL
                    ));
                    continue;
                }

                // 2. Cache Miss -> Query External RxCheck API
                Optional<RxCheckInteractionResult> apiResult = rxCheckClient.checkInteraction(drugA, drugB);
                if (apiResult.isPresent() && apiResult.get().found()) {
                    RxCheckInteractionResult interactionResult = apiResult.get();
                    String mappedSeverity = mapRxCheckSeverity(interactionResult.severity());
                    String description = buildInteractionDescription(drugA, drugB, interactionResult);

                    // 3. Accumulate / Cache into PostgreSQL Matrix
                    persistInteractionCache(drugA, drugB, mappedSeverity, description);

                    conflicts.add(new DdiConflictItem(
                            drugA,
                            drugB,
                            mappedSeverity,
                            description,
                            SOURCE_RXCHECK
                    ));
                }
            }
        }
        return conflicts;
    }

    private void persistInteractionCache(String drugA, String drugB, String severity, String description) {
        try {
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
        } catch (Exception exception) {
            log.warn("Failed to cache drug interaction {} + {}: {}", drugA, drugB, exception.getMessage());
        }
    }

    private static String mapRxCheckSeverity(String externalSeverity) {
        if (externalSeverity == null) {
            return PrescriptionConstants.SEVERITY_MODERATE;
        }
        String lower = externalSeverity.toLowerCase(Locale.ROOT);
        if (lower.contains("major") || lower.contains("severe") || lower.contains("contraindicated")) {
            return PrescriptionConstants.SEVERITY_SEVERE;
        }
        if (lower.contains("moderate")) {
            return PrescriptionConstants.SEVERITY_MODERATE;
        }
        return PrescriptionConstants.SEVERITY_MILD;
    }

    private static String normalizeSeverity(String severity) {
        if (severity == null) {
            return PrescriptionConstants.SEVERITY_NONE;
        }
        String lower = severity.toLowerCase(Locale.ROOT);
        if (lower.contains("severe") || lower.contains("nghiemtrong") || lower.contains("anaphylaxis")) {
            return PrescriptionConstants.SEVERITY_SEVERE;
        }
        if (lower.contains("moderate") || lower.contains("trungbinh")) {
            return PrescriptionConstants.SEVERITY_MODERATE;
        }
        if (lower.contains("mild") || lower.contains("nhe")) {
            return PrescriptionConstants.SEVERITY_MILD;
        }
        return severity.toUpperCase(Locale.ROOT);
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

    private static String resolveHighestAllergySeverity(List<AllergyConflictItem> conflicts) {
        if (conflicts.isEmpty()) {
            return PrescriptionConstants.SEVERITY_NONE;
        }
        int lowestRank = Integer.MAX_VALUE;
        String highestSeverity = PrescriptionConstants.SEVERITY_NONE;
        for (AllergyConflictItem item : conflicts) {
            int rank = AllergySeverity.rankOf(item.severity());
            if (rank < lowestRank) {
                lowestRank = rank;
                highestSeverity = item.severity().toUpperCase(Locale.ROOT);
            }
        }
        return highestSeverity;
    }

    private static String resolveHighestDdiSeverity(List<DdiConflictItem> conflicts) {
        if (conflicts.isEmpty()) {
            return PrescriptionConstants.SEVERITY_NONE;
        }
        for (DdiConflictItem item : conflicts) {
            if (PrescriptionConstants.SEVERITY_SEVERE.equalsIgnoreCase(item.severity())) {
                return PrescriptionConstants.SEVERITY_SEVERE;
            }
        }
        for (DdiConflictItem item : conflicts) {
            if (PrescriptionConstants.SEVERITY_MODERATE.equalsIgnoreCase(item.severity())) {
                return PrescriptionConstants.SEVERITY_MODERATE;
            }
        }
        return PrescriptionConstants.SEVERITY_MILD;
    }

    private static boolean isSevereAllergy(String severity) {
        if (severity == null) {
            return false;
        }
        return "ANAPHYLAXIS".equalsIgnoreCase(severity)
                || PrescriptionConstants.SEVERITY_SEVERE.equalsIgnoreCase(severity);
    }

    private static boolean isModerateAllergy(String severity) {
        if (severity == null) {
            return false;
        }
        return "MODERATE".equalsIgnoreCase(severity)
                || PrescriptionConstants.SEVERITY_MILD.equalsIgnoreCase(severity);
    }

    private static List<SafetyWarningItem> buildWarningList(List<AllergyConflictItem> allergyConflicts,
                                                            List<DdiConflictItem> ddiConflicts) {
        List<SafetyWarningItem> warnings = new ArrayList<>();
        for (AllergyConflictItem allergy : allergyConflicts) {
            warnings.add(new SafetyWarningItem(
                    "ALLERGY",
                    allergy.severity(),
                    "Dị ứng hoạt chất: " + allergy.activeIngredient(),
                    allergy.explanation()
            ));
        }
        for (DdiConflictItem ddi : ddiConflicts) {
            warnings.add(new SafetyWarningItem(
                    "INTERACTION",
                    ddi.severity(),
                    "Tương tác: %s + %s [%s]".formatted(ddi.ingredientA(), ddi.ingredientB(), ddi.severity()),
                    ddi.description()
            ));
        }
        return warnings;
    }

    private String serializeWarnings(List<SafetyWarningItem> warnings) {
        try {
            return objectMapper.writeValueAsString(warnings);
        } catch (JacksonException exception) {
            log.error("Failed to serialize medication safety warnings to JSON", exception);
            return "[]";
        }
    }

    private List<SafetyWarningItem> deserializeWarnings(String json) {
        if (json == null || json.isBlank() || "[]".equals(json.trim())) {
            return Collections.emptyList();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<SafetyWarningItem>>() {});
        } catch (JacksonException exception) {
            log.warn("Failed to parse safety warnings JSON: {}", exception.getMessage());
            return Collections.emptyList();
        }
    }
}
