package com.hpms.util;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Matches a prescribed active ingredient against an allergen recorded for the patient.
 * <p>
 * Both names are put in search form (lower case, accents removed) and cut into words; they match when the words of
 * one appear, consecutively and in order, among the words of the other. Whole words matter: a plain substring test
 * would flag {@code penicillamine} for a {@code penicillin} allergy, and a doctor who sees false alarms learns to
 * ignore real ones. Matching either way round keeps salt and form suffixes working: an {@code amoxicillin} allergy
 * still matches {@code amoxicillin trihydrate}, and a {@code penicillin g} allergy matches {@code penicillin g}.
 */
public final class IngredientMatcher {

    /** Anything that is not a letter or a digit separates words ("co-trimoxazole", "vitamin b12 (cyano...)"). */
    private static final Pattern WORD_SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}]+");

    private IngredientMatcher() {
    }

    /**
     * Whether the prescribed ingredient and the recorded allergen name the same substance, word for word.
     *
     * @param ingredient active ingredient of a prescribed medication
     * @param allergen   active ingredient of a recorded allergy
     * @return {@code false} when either name is {@code null} or has no word in it
     */
    public static boolean matchesAllergen(String ingredient, String allergen) {
        List<String> ingredientWords = words(ingredient);
        List<String> allergenWords = words(allergen);
        if (ingredientWords.isEmpty() || allergenWords.isEmpty()) {
            return false;
        }
        return Collections.indexOfSubList(ingredientWords, allergenWords) >= 0
                || Collections.indexOfSubList(allergenWords, ingredientWords) >= 0;
    }

    private static List<String> words(String name) {
        String searchForm = VietnameseText.toSearchForm(name);
        if (searchForm == null || searchForm.isEmpty()) {
            return List.of();
        }
        return Arrays.stream(WORD_SEPARATOR.split(searchForm)).filter(word -> !word.isEmpty()).toList();
    }
}
