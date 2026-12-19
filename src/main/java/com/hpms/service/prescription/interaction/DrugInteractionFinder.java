package com.hpms.service.prescription.interaction;

import java.util.List;

/** Finds the interactions between the active ingredients of a prescription. */
public interface DrugInteractionFinder {

    /**
     * Looks every pair of ingredients up in the cached answers of RxCheck, then in the internal interaction table,
     * and only then asks RxCheck itself. Never fails because RxCheck or the cache is down: the pairs left without an
     * answer are reported as unverified. Must be called outside a transaction, as it may wait for RxCheck.
     *
     * @param activeIngredients the different ingredients of the prescription; fewer than two have no pair to check
     */
    InteractionFindings findInteractions(List<String> activeIngredients);
}
