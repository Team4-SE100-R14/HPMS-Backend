package com.hpms.dto.response.prescription;

import com.hpms.entity.prescription.MedicationSafetyCheck;

import java.time.Instant;
import java.util.List;

/**
 * Snapshot result of an electronic prescription medication safety evaluation (UC-PRES-04.3, 04.4, 04.5).
 * Encapsulates allergy checks, drug-drug interaction alerts and the deterministic system decision.
 *
 * @param checkId               unique safety check snapshot code ({@code KTAT-YY-xxxx})
 * @param prescriptionId        associated prescription identifier
 * @param evaluationDateTime    timestamp when the safety evaluation completed
 * @param systemDecision        governing outcome: {@code ALLOW}, {@code WARNING}, or {@code BLOCK}
 * @param canProceed            whether the prescription can be locked (true when ALLOW, or justified WARNING, and
 *                              the check is not {@code stale})
 * @param stale                 true when the draft was saved after this check ran: the check no longer describes the
 *                              current lines, cannot be used to lock, and must be run again
 * @param clinicalJustification clinical rationale entered by the examining doctor
 * @param allergyCheckResult    status of the allergy cross-check: {@code PASSED} or {@code CONFLICT}
 * @param allergySeverity       highest allergy severity found (e.g., NONE, MILD, MODERATE, SEVERE, ANAPHYLAXIS)
 * @param ddiCheckResult        status of the DDI evaluation: {@code PASSED}, {@code CONFLICT}, or {@code UNVERIFIED}
 *                              when no conflict was found but some ingredient pairs could not be looked up (each
 *                              such pair also gets an {@code INTERACTION_UNVERIFIED} card in {@code warnings})
 * @param ddiSeverity           highest interaction severity (e.g., NONE, MILD, MODERATE, SEVERE)
 * @param interactionSource     origin of the DDI data (e.g., "rxcheck / internal")
 * @param warnings              list of formatted clinical warnings presented to the clinician
 * @param allergyConflicts      specific allergy conflict details
 * @param ddiConflicts          specific drug interaction details
 */
public record SafetyCheckResponse(
        String checkId,
        String prescriptionId,
        Instant evaluationDateTime,
        String systemDecision,
        boolean canProceed,
        boolean stale,
        String clinicalJustification,
        String allergyCheckResult,
        String allergySeverity,
        String ddiCheckResult,
        String ddiSeverity,
        String interactionSource,
        List<SafetyWarningItem> warnings,
        List<AllergyConflictItem> allergyConflicts,
        List<DdiConflictItem> ddiConflicts
) {

    /** Formatted warning card item displayed to the examining clinician on the prescribing workspace. */
    public record SafetyWarningItem(
            String warningType,
            String severity,
            String title,
            String message
    ) {}

    /** Active pharmaceutical allergen sensitivity detected for the patient. */
    public record AllergyConflictItem(
            String activeIngredient,
            String severity,
            String clinicalManifestation,
            String explanation
    ) {}

    /** Drug-drug interaction detected between two active ingredients. */
    public record DdiConflictItem(
            String ingredientA,
            String ingredientB,
            String severity,
            String description,
            String source
    ) {}

    public static SafetyCheckResponse from(MedicationSafetyCheck entity,
                                           boolean canProceed,
                                           boolean stale,
                                           List<SafetyWarningItem> warnings,
                                           List<AllergyConflictItem> allergyConflicts,
                                           List<DdiConflictItem> ddiConflicts) {
        return new SafetyCheckResponse(
                entity.getCheckId(),
                entity.getPrescription().getPrescriptionId(),
                entity.getEvaluationDateTime(),
                entity.getSystemDecision(),
                canProceed,
                stale,
                entity.getClinicalJustification(),
                entity.getAllergyCheckResult(),
                entity.getAllergySeverity(),
                entity.getDdiCheckResult(),
                entity.getDdiSeverity(),
                entity.getInteractionSource(),
                warnings,
                allergyConflicts,
                ddiConflicts
        );
    }
}
