package com.hpms.service.prescription.interaction.impl;

import com.hpms.constant.PrescriptionConstants;
import com.hpms.dto.response.prescription.SafetyCheckResponse.DdiConflictItem;
import com.hpms.entity.prescription.DrugInteraction;
import com.hpms.enums.DdiSeverity;
import com.hpms.repository.prescription.DrugInteractionRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.prescription.interaction.DrugInteractionFinder;
import com.hpms.service.prescription.interaction.IngredientPair;
import com.hpms.service.prescription.interaction.InteractionAnswer;
import com.hpms.service.prescription.interaction.InteractionAnswerCache;
import com.hpms.service.prescription.interaction.InteractionFindings;
import com.hpms.service.prescription.rxcheck.RxCheckClient;
import com.hpms.service.prescription.rxcheck.RxCheckInteractionResult;
import com.hpms.service.prescription.rxcheck.RxCheckLookup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Looks pairs of ingredients up in three places, the cheapest first. Each place only gets the pairs the one before
 * did not know, and no database transaction is open while Redis or RxCheck is waited for.
 */
@Service
public class DrugInteractionFinderImpl implements DrugInteractionFinder {

    private static final Logger log = LoggerFactory.getLogger(DrugInteractionFinderImpl.class);

    private final InteractionAnswerCache answerCache;
    private final DrugInteractionRepository interactionRepository;
    private final RxCheckClient rxCheckClient;
    private final CodeGenerator codeGenerator;
    private final TransactionTemplate readTransaction;
    private final TransactionTemplate saveTransaction;

    public DrugInteractionFinderImpl(InteractionAnswerCache answerCache,
                                     DrugInteractionRepository interactionRepository,
                                     RxCheckClient rxCheckClient,
                                     CodeGenerator codeGenerator,
                                     PlatformTransactionManager transactionManager) {
        this.answerCache = answerCache;
        this.interactionRepository = interactionRepository;
        this.rxCheckClient = rxCheckClient;
        this.codeGenerator = codeGenerator;
        this.readTransaction = new TransactionTemplate(transactionManager);
        this.readTransaction.setReadOnly(true);
        this.saveTransaction = new TransactionTemplate(transactionManager);
        this.saveTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public InteractionFindings findInteractions(List<String> activeIngredients) {
        List<IngredientPair> pairs = pairsOf(activeIngredients);
        if (pairs.isEmpty()) {
            return new InteractionFindings(List.of(), List.of());
        }
        Map<IngredientPair, InteractionAnswer> cachedAnswers = answerCache.findAnswers(pairs);
        List<IngredientPair> pairsNotCached = without(pairs, cachedAnswers);

        Map<IngredientPair, DdiConflictItem> internalConflicts = pairsNotCached.isEmpty()
                ? Map.of() : readTransaction.execute(status -> findInInternalTable(pairsNotCached));
        List<IngredientPair> pairsToAsk = without(pairsNotCached, internalConflicts);

        Map<IngredientPair, InteractionAnswer> newAnswers = askRxCheck(pairsToAsk);
        rememberAnswers(newAnswers);

        List<DdiConflictItem> conflicts = new ArrayList<>(internalConflicts.values());
        for (IngredientPair pair : pairs) {
            InteractionAnswer answer = cachedAnswers.getOrDefault(pair, newAnswers.get(pair));
            if (answer != null && answer.interactionFound()) {
                conflicts.add(toConflict(pair, answer));
            }
        }
        return new InteractionFindings(conflicts, without(pairsToAsk, newAnswers));
    }

    /** Every combination of two ingredients. */
    private static List<IngredientPair> pairsOf(List<String> ingredients) {
        List<IngredientPair> pairs = new ArrayList<>();
        for (int i = 0; i < ingredients.size(); i++) {
            for (int j = i + 1; j < ingredients.size(); j++) {
                pairs.add(new IngredientPair(ingredients.get(i), ingredients.get(j)));
            }
        }
        return pairs;
    }

    private static List<IngredientPair> without(List<IngredientPair> pairs, Map<IngredientPair, ?> known) {
        return pairs.stream().filter(pair -> !known.containsKey(pair)).toList();
    }

    /** The interactions the internal table holds; a pair it does not hold is unknown, not harmless. */
    private Map<IngredientPair, DdiConflictItem> findInInternalTable(List<IngredientPair> pairs) {
        Map<IngredientPair, DdiConflictItem> conflicts = new LinkedHashMap<>();
        for (IngredientPair pair : pairs) {
            interactionRepository.findByPair(pair.ingredientA(), pair.ingredientB())
                    .ifPresent(interaction -> conflicts.put(pair, new DdiConflictItem(
                            pair.ingredientA(), pair.ingredientB(),
                            DdiSeverity.from(interaction.getSeverity()).name(),
                            interaction.getDescription(),
                            PrescriptionConstants.INTERACTION_SOURCE_INTERNAL)));
        }
        return conflicts;
    }

    /** Asks RxCheck about each pair; a pair it gives no answer for is left out of the map. */
    private Map<IngredientPair, InteractionAnswer> askRxCheck(List<IngredientPair> pairs) {
        Map<IngredientPair, InteractionAnswer> answers = new LinkedHashMap<>();
        for (IngredientPair pair : pairs) {
            RxCheckLookup lookup = rxCheckClient.checkInteraction(pair.ingredientA(), pair.ingredientB());
            // A client breaking its never-null contract is treated as the lookup failing, never as a pass.
            if (lookup == null || lookup.isUnavailable()) {
                continue;
            }
            answers.put(pair, lookup.isInteractionFound()
                    ? toAnswer(pair, lookup.interaction()) : InteractionAnswer.none());
        }
        return answers;
    }

    /** Caches every new answer and adds the interactions among them to the internal table. */
    private void rememberAnswers(Map<IngredientPair, InteractionAnswer> newAnswers) {
        if (newAnswers.isEmpty()) {
            return;
        }
        answerCache.saveAnswers(newAnswers);
        newAnswers.forEach((pair, answer) -> {
            if (answer.interactionFound()) {
                addToInternalTable(pair, answer);
            }
        });
    }

    /** Each pair in its own transaction: losing the race for a pair must not fail the safety check. */
    private void addToInternalTable(IngredientPair pair, InteractionAnswer answer) {
        try {
            saveTransaction.executeWithoutResult(status -> {
                if (interactionRepository.findByPair(pair.ingredientA(), pair.ingredientB()).isPresent()) {
                    return;
                }
                String interactionId = codeGenerator.next(PrescriptionConstants.INTERACTION_CODE_PREFIX);
                interactionRepository.saveAndFlush(DrugInteraction.builder()
                        .interactionId(interactionId)
                        .ingredientA(pair.ingredientA())
                        .ingredientB(pair.ingredientB())
                        .severity(answer.severity().name())
                        .description(answer.description())
                        .build());
                log.info("Added drug interaction to the internal table: {} + {} [{}]",
                        pair.ingredientA(), pair.ingredientB(), answer.severity());
            });
        } catch (RuntimeException exception) {
            log.warn("Failed to add drug interaction {} + {} to the internal table: {}",
                    pair.ingredientA(), pair.ingredientB(), exception.getMessage());
        }
    }

    private static DdiConflictItem toConflict(IngredientPair pair, InteractionAnswer answer) {
        return new DdiConflictItem(pair.ingredientA(), pair.ingredientB(), answer.severity().name(),
                answer.description(), PrescriptionConstants.INTERACTION_SOURCE_RXCHECK);
    }

    private static InteractionAnswer toAnswer(IngredientPair pair, RxCheckInteractionResult result) {
        return InteractionAnswer.found(toHospitalSeverity(result.severity()), describe(pair, result));
    }

    /** RxCheck grades in its own words; a missing grade counts as moderate, so that it is not overlooked. */
    private static DdiSeverity toHospitalSeverity(String rxCheckSeverity) {
        if (rxCheckSeverity == null) {
            return DdiSeverity.MODERATE;
        }
        String lower = rxCheckSeverity.toLowerCase(Locale.ROOT);
        if (lower.contains("major") || lower.contains("severe") || lower.contains("contraindicated")) {
            return DdiSeverity.SEVERE;
        }
        return lower.contains("moderate") ? DdiSeverity.MODERATE : DdiSeverity.MILD;
    }

    private static String describe(IngredientPair pair, RxCheckInteractionResult result) {
        if (result.clinicalSignificance() != null && !result.clinicalSignificance().isBlank()) {
            return result.clinicalSignificance();
        }
        if (result.mechanism() != null && !result.mechanism().isBlank()) {
            return result.mechanism();
        }
        return "Phát hiện tương tác thuốc giữa %s và %s từ cơ sở dữ liệu RxCheck."
                .formatted(pair.ingredientA(), pair.ingredientB());
    }
}
