package com.hpms.service.prescription.interaction;

import java.util.List;
import java.util.Map;

/**
 * Remembers for a limited time what RxCheck answered about a pair of ingredients, whichever of the two comes first.
 * Only answers of RxCheck belong here: never a failed lookup, and never a row of the internal interaction table. An
 * outage of the cache is a miss, not an error.
 */
public interface InteractionAnswerCache {

    /** @return the remembered answers; a pair without one is not in the map */
    Map<IngredientPair, InteractionAnswer> findAnswers(List<IngredientPair> pairs);

    /** Remembers the answers, replacing older ones about the same pairs. */
    void saveAnswers(Map<IngredientPair, InteractionAnswer> answers);
}
