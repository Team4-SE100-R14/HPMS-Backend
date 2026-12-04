package com.hpms.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IngredientMatcherTest {

    @Test
    @DisplayName("The same ingredient matches whatever the case, accents or surrounding spaces")
    void sameIngredient() {
        assertThat(IngredientMatcher.matchesAllergen("Paracetamol", "paracetamol")).isTrue();
        assertThat(IngredientMatcher.matchesAllergen("  Amoxicillin ", "AMOXICILLIN")).isTrue();
        assertThat(IngredientMatcher.matchesAllergen("Acid acetylsalicylic", "acid acetylsalicylic")).isTrue();
        assertThat(IngredientMatcher.matchesAllergen("Cefuroxim", "Cefuroxím")).isTrue();
    }

    @Test
    @DisplayName("A word that only starts like the allergen does not match: penicillin vs penicillamine")
    void substringOfAWordDoesNotMatch() {
        assertThat(IngredientMatcher.matchesAllergen("Penicillamine", "Penicillin")).isFalse();
        assertThat(IngredientMatcher.matchesAllergen("Penicillin", "Penicillamine")).isFalse();
        assertThat(IngredientMatcher.matchesAllergen("Metformin", "Formin")).isFalse();
        assertThat(IngredientMatcher.matchesAllergen("Clarithromycin", "Erythromycin")).isFalse();
    }

    @Test
    @DisplayName("A salt or form added to the ingredient still matches the base allergen, both ways round")
    void saltOrFormStillMatches() {
        assertThat(IngredientMatcher.matchesAllergen("Amoxicillin trihydrate", "Amoxicillin")).isTrue();
        assertThat(IngredientMatcher.matchesAllergen("Amoxicillin", "Amoxicillin trihydrate")).isTrue();
        assertThat(IngredientMatcher.matchesAllergen("Penicillin G", "Penicillin G")).isTrue();
        assertThat(IngredientMatcher.matchesAllergen("Natri diclofenac", "Diclofenac")).isTrue();
    }

    @Test
    @DisplayName("Punctuation separates words: co-trimoxazole and co trimoxazole are the same")
    void punctuationSeparatesWords() {
        assertThat(IngredientMatcher.matchesAllergen("Co-trimoxazole", "co trimoxazole")).isTrue();
        assertThat(IngredientMatcher.matchesAllergen("Vitamin B12 (cyanocobalamin)", "cyanocobalamin")).isTrue();
    }

    @Test
    @DisplayName("Words must be consecutive and in order: a multi-word allergen is not matched piecemeal")
    void multiWordAllergenNeedsTheWholeRun() {
        assertThat(IngredientMatcher.matchesAllergen("Acid clavulanic", "acid acetylsalicylic")).isFalse();
        assertThat(IngredientMatcher.matchesAllergen("Acetylsalicylic acid", "acid acetylsalicylic")).isFalse();
    }

    @Test
    @DisplayName("Null, empty or punctuation-only names never match")
    void emptyNamesNeverMatch() {
        assertThat(IngredientMatcher.matchesAllergen(null, "Paracetamol")).isFalse();
        assertThat(IngredientMatcher.matchesAllergen("Paracetamol", null)).isFalse();
        assertThat(IngredientMatcher.matchesAllergen("", "Paracetamol")).isFalse();
        assertThat(IngredientMatcher.matchesAllergen("Paracetamol", "   ")).isFalse();
        assertThat(IngredientMatcher.matchesAllergen("--", "--")).isFalse();
    }
}
