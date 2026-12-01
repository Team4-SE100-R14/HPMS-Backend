package com.hpms.mapper;

import com.hpms.constant.PrescriptionConstants;
import com.hpms.dto.response.prescription.SafetyCheckResponse.AllergyConflictItem;
import com.hpms.dto.response.prescription.SafetyCheckResponse.DdiConflictItem;
import com.hpms.dto.response.prescription.SafetyCheckResponse.SafetyWarningItem;
import com.hpms.entity.prescription.StoredSafetyWarning;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PrescriptionMapperTest {

    private static final AllergyConflictItem ALLERGY = new AllergyConflictItem(
            "Aspirin", "MILD", "Mề đay", "Bệnh nhân có tiền sử dị ứng với hoạt chất Aspirin");
    private static final DdiConflictItem INTERACTION = new DdiConflictItem(
            "Warfarin", "Aspirin", "MODERATE", "Tăng nguy cơ chảy máu", "internal / cache");

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("An allergy conflict becomes an ALLERGY card that keeps the allergen and the reaction")
    void allergyToStoredWarning() {
        StoredSafetyWarning stored = PrescriptionMapper.toStoredWarning(ALLERGY);

        assertThat(stored.warningType()).isEqualTo(PrescriptionConstants.WARNING_TYPE_ALLERGY);
        assertThat(stored.severity()).isEqualTo("MILD");
        assertThat(stored.title()).isEqualTo("Dị ứng hoạt chất: Aspirin");
        assertThat(stored.activeIngredient()).isEqualTo("Aspirin");
        assertThat(stored.clinicalManifestation()).isEqualTo("Mề đay");
        assertThat(stored.ingredientA()).isNull();
    }

    @Test
    @DisplayName("An interaction becomes an INTERACTION card that keeps the pair and its source")
    void interactionToStoredWarning() {
        StoredSafetyWarning stored = PrescriptionMapper.toStoredWarning(INTERACTION);

        assertThat(stored.warningType()).isEqualTo(PrescriptionConstants.WARNING_TYPE_INTERACTION);
        assertThat(stored.title()).isEqualTo("Tương tác: Warfarin + Aspirin [MODERATE]");
        assertThat(stored.ingredientA()).isEqualTo("Warfarin");
        assertThat(stored.ingredientB()).isEqualTo("Aspirin");
        assertThat(stored.source()).isEqualTo("internal / cache");
        assertThat(stored.activeIngredient()).isNull();
    }

    @Test
    @DisplayName("An unverified pair becomes an INFO card naming both ingredients, with no source")
    void unverifiedPairToStoredWarning() {
        StoredSafetyWarning stored = PrescriptionMapper.toUnverifiedInteractionWarning("Metformin", "Ciprofloxacin");

        assertThat(stored.warningType()).isEqualTo(PrescriptionConstants.WARNING_TYPE_INTERACTION_UNVERIFIED);
        assertThat(stored.severity()).isEqualTo(PrescriptionConstants.WARNING_SEVERITY_INFO);
        assertThat(stored.title()).contains("Metformin").contains("Ciprofloxacin");
        assertThat(stored.message()).contains("RxCheck");
        assertThat(stored.source()).isNull();
    }

    @Test
    @DisplayName("Stored entries read back as the same cards and the same conflicts they were built from")
    void storedEntriesRoundTrip() {
        List<StoredSafetyWarning> stored = List.of(
                PrescriptionMapper.toStoredWarning(ALLERGY),
                PrescriptionMapper.toStoredWarning(INTERACTION),
                PrescriptionMapper.toUnverifiedInteractionWarning("Metformin", "Ciprofloxacin"));

        assertThat(PrescriptionMapper.toAllergyConflicts(stored)).containsExactly(ALLERGY);
        // The unverified pair is a card, not a conflict.
        assertThat(PrescriptionMapper.toDdiConflicts(stored)).containsExactly(INTERACTION);
        assertThat(PrescriptionMapper.toWarningItems(stored)).extracting(SafetyWarningItem::warningType)
                .containsExactly(PrescriptionConstants.WARNING_TYPE_ALLERGY,
                        PrescriptionConstants.WARNING_TYPE_INTERACTION,
                        PrescriptionConstants.WARNING_TYPE_INTERACTION_UNVERIFIED);
    }

    @Test
    @DisplayName("Entries written before conflicts were stored give their cards but no structured conflict")
    void legacyEntriesGiveNoConflicts() {
        List<StoredSafetyWarning> legacy = List.of(
                new StoredSafetyWarning("ALLERGY", "MILD", "Dị ứng", "...", null, null, null, null, null),
                new StoredSafetyWarning("INTERACTION", "MODERATE", "Tương tác", "...", null, null, "Warfarin", null,
                        null));

        assertThat(PrescriptionMapper.toWarningItems(legacy)).hasSize(2);
        assertThat(PrescriptionMapper.toAllergyConflicts(legacy)).isEmpty();
        assertThat(PrescriptionMapper.toDdiConflicts(legacy)).isEmpty();
    }

    @Test
    @DisplayName("JSON keeps only the fields an entry has, and reads back to an equal entry")
    void jsonLeavesOutAbsentFields() {
        StoredSafetyWarning stored = PrescriptionMapper.toStoredWarning(ALLERGY);

        String json = objectMapper.writeValueAsString(List.of(stored));
        List<StoredSafetyWarning> readBack = objectMapper.readValue(json, new TypeReference<>() {
        });

        assertThat(json).doesNotContain("ingredientA").doesNotContain("source");
        assertThat(readBack).containsExactly(stored);
    }
}
