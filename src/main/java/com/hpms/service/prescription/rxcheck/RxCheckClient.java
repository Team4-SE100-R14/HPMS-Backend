package com.hpms.service.prescription.rxcheck;

/**
 * Client interface for interacting with the external RxCheck Drug-Drug Interaction service (UC-PRES-04.4).
 */
public interface RxCheckClient {

    /**
     * Checks for known drug-drug interactions between two active pharmacological substances.
     * Never throws: a lookup that fails or is skipped is reported as {@link RxCheckLookup#unavailable()}, so the
     * prescribing workflow keeps going while the clinician is told that the pair could not be verified.
     *
     * @param drug1 active ingredient name of the first drug
     * @param drug2 active ingredient name of the second drug
     * @return the interaction when one is on record, a verified "no interaction", or "unavailable"
     */
    RxCheckLookup checkInteraction(String drug1, String drug2);
}
