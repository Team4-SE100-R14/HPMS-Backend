package com.hpms.service.prescription.rxcheck;

import java.util.List;

/**
 * Result returned by the RxCheck drug-drug interaction API.
 *
 * @param found                whether an interaction record was found in the dataset
 * @param severity             the severity reported by RxCheck (major, moderate, minor)
 * @param severityScore        numeric score if provided
 * @param mechanism            pharmacological mechanism
 * @param clinicalSignificance clinical consequence summary
 * @param management           recommended patient management strategy
 * @param sources              underlying evidence sources (e.g. DDInter, openFDA)
 */
public record RxCheckInteractionResult(
        boolean found,
        String severity,
        Integer severityScore,
        String mechanism,
        String clinicalSignificance,
        String management,
        List<String> sources
) {}
