package com.hpms.service.prescription.interaction.impl;

import com.hpms.dto.response.prescription.SafetyCheckResponse.DdiConflictItem;
import com.hpms.entity.prescription.DrugInteraction;
import com.hpms.enums.DdiSeverity;
import com.hpms.repository.prescription.DrugInteractionRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.prescription.interaction.IngredientPair;
import com.hpms.service.prescription.interaction.InteractionAnswer;
import com.hpms.service.prescription.interaction.InteractionAnswerCache;
import com.hpms.service.prescription.interaction.InteractionFindings;
import com.hpms.service.prescription.rxcheck.RxCheckClient;
import com.hpms.service.prescription.rxcheck.RxCheckInteractionResult;
import com.hpms.service.prescription.rxcheck.RxCheckLookup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DrugInteractionFinderImplTest {

    private static final IngredientPair WARFARIN_ASPIRIN = new IngredientPair("Warfarin", "Aspirin");
    private static final IngredientPair WARFARIN_OMEPRAZOLE = new IngredientPair("Warfarin", "Omeprazole");
    private static final IngredientPair ASPIRIN_OMEPRAZOLE = new IngredientPair("Aspirin", "Omeprazole");

    @Mock private InteractionAnswerCache answerCache;
    @Mock private DrugInteractionRepository interactionRepository;
    @Mock private RxCheckClient rxCheckClient;
    @Mock private CodeGenerator codeGenerator;
    @Mock private PlatformTransactionManager transactionManager;

    private DrugInteractionFinderImpl finder;

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        when(interactionRepository.findByPair(anyString(), anyString())).thenReturn(Optional.empty());
        when(rxCheckClient.checkInteraction(anyString(), anyString())).thenReturn(RxCheckLookup.unavailable());
        finder = new DrugInteractionFinderImpl(answerCache, interactionRepository, rxCheckClient, codeGenerator,
                transactionManager);
    }

    @Test
    @DisplayName("A cached interaction is reported as coming from RxCheck; neither the table nor RxCheck is asked")
    void usesCachedInteraction() {
        givenCached(Map.of(WARFARIN_ASPIRIN, InteractionAnswer.found(DdiSeverity.SEVERE, "High bleeding risk")));

        InteractionFindings findings = finder.findInteractions(List.of("Warfarin", "Aspirin"));

        assertThat(findings.conflicts()).containsExactly(new DdiConflictItem(
                "Warfarin", "Aspirin", "SEVERE", "High bleeding risk", "rxcheck / external"));
        assertThat(findings.unverifiedPairs()).isEmpty();
        verifyNoInteractions(interactionRepository, rxCheckClient, transactionManager);
        verify(answerCache, never()).saveAnswers(any());
    }

    @Test
    @DisplayName("A cached \"no interaction\" is a verified answer, even while RxCheck is down")
    void usesCachedNoInteraction() {
        givenCached(Map.of(WARFARIN_ASPIRIN, InteractionAnswer.none()));

        InteractionFindings findings = finder.findInteractions(List.of("Warfarin", "Aspirin"));

        assertThat(findings.conflicts()).isEmpty();
        assertThat(findings.unverifiedPairs()).isEmpty();
        verifyNoInteractions(rxCheckClient);
    }

    @Test
    @DisplayName("Each place only gets the pairs the one before did not know")
    void asksEachPlaceForWhatIsMissing() {
        givenCached(Map.of(WARFARIN_ASPIRIN, InteractionAnswer.none()));
        when(interactionRepository.findByPair("Warfarin", "Omeprazole")).thenReturn(Optional.of(
                DrugInteraction.builder().interactionId("TT-1").ingredientA("Omeprazole").ingredientB("Warfarin")
                        .severity("MODERATE").description("Raises INR").build()));
        when(rxCheckClient.checkInteraction("Aspirin", "Omeprazole")).thenReturn(RxCheckLookup.noInteraction());

        InteractionFindings findings = finder.findInteractions(List.of("Warfarin", "Aspirin", "Omeprazole"));

        assertThat(findings.conflicts()).containsExactly(new DdiConflictItem(
                "Warfarin", "Omeprazole", "MODERATE", "Raises INR", "internal / cache"));
        assertThat(findings.unverifiedPairs()).isEmpty();
        verify(interactionRepository, never()).findByPair("Warfarin", "Aspirin");
        verify(rxCheckClient, never()).checkInteraction("Warfarin", "Omeprazole");
        verify(answerCache).saveAnswers(Map.of(ASPIRIN_OMEPRAZOLE, InteractionAnswer.none()));
        verify(interactionRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("A new interaction is cached and added to the internal table")
    void remembersNewInteraction() {
        when(codeGenerator.next("TT")).thenReturn("TT-26-0001");
        when(rxCheckClient.checkInteraction("Warfarin", "Aspirin")).thenReturn(RxCheckLookup.interactionFound(
                new RxCheckInteractionResult(true, "major", 4, "Platelet inhibition", "High bleeding risk",
                        "Monitor INR", List.of("DDInter"))));

        finder.findInteractions(List.of("Warfarin", "Aspirin"));

        verify(answerCache).saveAnswers(Map.of(WARFARIN_ASPIRIN,
                InteractionAnswer.found(DdiSeverity.SEVERE, "High bleeding risk")));
        ArgumentCaptor<DrugInteraction> saved = ArgumentCaptor.forClass(DrugInteraction.class);
        verify(interactionRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getSeverity()).isEqualTo("SEVERE");
    }

    @Test
    @DisplayName("A pair nobody can answer for is unverified and is remembered nowhere")
    void unavailablePairIsUnverified() {
        InteractionFindings findings = finder.findInteractions(List.of("Warfarin", "Omeprazole"));

        assertThat(findings.conflicts()).isEmpty();
        assertThat(findings.unverifiedPairs()).containsExactly(WARFARIN_OMEPRAZOLE);
        verify(answerCache, never()).saveAnswers(any());
        verify(interactionRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Fewer than two ingredients: nothing is looked up")
    void singleIngredient() {
        assertThat(finder.findInteractions(List.of("Warfarin")).conflicts()).isEmpty();
        verifyNoInteractions(answerCache, interactionRepository, rxCheckClient);
    }

    private void givenCached(Map<IngredientPair, InteractionAnswer> answers) {
        when(answerCache.findAnswers(anyList())).thenReturn(answers);
    }
}
