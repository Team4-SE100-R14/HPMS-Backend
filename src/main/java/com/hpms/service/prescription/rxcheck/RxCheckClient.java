package com.hpms.service.prescription.rxcheck;

import java.util.Optional;

/**
 * Client interface for interacting with the external RxCheck Drug-Drug Interaction service (UC-PRES-04.4).
 */
public interface RxCheckClient {

    /**
     * Checks for known drug-drug interactions between two active pharmacological substances.
     *
     * @param drug1 active ingredient name of the first drug
     * @param drug2 active ingredient name of the second drug
     * @return interaction details if a record exists in the active dataset, or empty if no interaction or API failure
     */
    Optional<RxCheckInteractionResult> checkInteraction(String drug1, String drug2);
}
