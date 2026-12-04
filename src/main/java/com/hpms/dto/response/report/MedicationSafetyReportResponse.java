package com.hpms.dto.response.report;

import com.hpms.enums.DdiSeverity;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * UC-REPORT-04 over the locked prescriptions of the period. Severity names are {@code SEVERE}, {@code MODERATE},
 * {@code MILD} (an anaphylactic allergy counts as severe). The severity filter narrows the figures taken from warning
 * cards (warnings, pairs, overrides, unresolved); the prescription and compliance figures always cover every
 * locked prescription of the doctor and medication filters. A prescription without a safety check is a compliance
 * finding, never taken for safe.
 *
 * <p>{@code unresolvedSevere} must be 0: a locked prescription never keeps a severe interaction or allergy.
 * The lists hold at most {@code MAX_CASE_LIST} entries, newest first; the counts cover all.
 */
public record MedicationSafetyReportResponse(
        LocalDate from,
        LocalDate to,
        List<DdiSeverity> severities,
        String doctorId,
        String medication,
        Instant generatedAt,
        boolean empty,
        long lockedPrescriptions,
        long checkedPrescriptions,
        long missingCheckCount,
        long unreadableChecks,
        WarningCounts warnings,
        long unverifiedInteractions,
        long overrideCount,
        long overridesWithoutReason,
        long unresolvedSevere,
        List<OverrideCase> overrides,
        List<InteractionPair> topPairs,
        List<DoctorCompliance> doctors,
        List<MissingCheck> missingChecks
) {

    public record WarningCounts(long severe, long moderate, long mild) {
    }

    /** A prescription locked over a warning, with the doctor's clinical justification. */
    public record OverrideCase(String prescriptionCode, String doctorId, String doctorName, DdiSeverity severity,
                           String justification, Instant prescribedAt) {
    }

    public record InteractionPair(String ingredientA, String ingredientB, DdiSeverity severity, long count) {
    }

    /** {@code complianceRate} is the percent of the doctor's locked prescriptions that have a safety check. */
    public record DoctorCompliance(String doctorId, String doctorName, long lockedPrescriptions,
                                   long checkedPrescriptions, long missingCheckCount, long overrideCount,
                                   long overridesWithoutReason, double complianceRate) {
    }

    /** A locked prescription with no safety check: a high-severity compliance finding. */
    public record MissingCheck(String prescriptionCode, String doctorId, String doctorName, Instant prescribedAt) {
    }
}
