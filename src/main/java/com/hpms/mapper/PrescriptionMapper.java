package com.hpms.mapper;

import com.hpms.constant.PrescriptionConstants;
import com.hpms.dto.response.prescription.PrescriptionResponse;
import com.hpms.dto.response.prescription.SafetyCheckResponse.AllergyConflictItem;
import com.hpms.dto.response.prescription.SafetyCheckResponse.DdiConflictItem;
import com.hpms.dto.response.prescription.SafetyCheckResponse.SafetyWarningItem;
import com.hpms.entity.prescription.Medication;
import com.hpms.entity.prescription.Prescription;
import com.hpms.entity.prescription.PrescriptionDetail;
import com.hpms.entity.prescription.StoredSafetyWarning;

import java.util.List;

/**
 * Turns prescriptions and their lines into what a screen reads, and safety check findings into the snapshot entries
 * stored in {@code medication_safety_check.warning_list_json} and back.
 */
public final class PrescriptionMapper {

    private PrescriptionMapper() {
    }

    public static PrescriptionResponse toResponse(Prescription prescription, List<PrescriptionDetail> lines) {
        return PrescriptionResponse.from(prescription, lines);
    }

    public static PrescriptionResponse.Line toLine(PrescriptionDetail line) {
        return PrescriptionResponse.Line.from(line);
    }

    public static PrescriptionResponse.MedicationSummary toMedication(Medication medication) {
        return PrescriptionResponse.MedicationSummary.from(medication);
    }

    // ------------------------------------------------------------------
    // Safety check findings -> stored snapshot entries
    // ------------------------------------------------------------------

    /** The card for an allergy conflict, keeping the conflict itself. */
    public static StoredSafetyWarning toStoredWarning(AllergyConflictItem allergy) {
        return new StoredSafetyWarning(
                PrescriptionConstants.WARNING_TYPE_ALLERGY,
                allergy.severity(),
                "Dị ứng hoạt chất: " + allergy.activeIngredient(),
                allergy.explanation(),
                allergy.activeIngredient(),
                allergy.clinicalManifestation(),
                null, null, null);
    }

    /** The card for a drug-drug interaction, keeping the interacting pair and where it came from. */
    public static StoredSafetyWarning toStoredWarning(DdiConflictItem interaction) {
        return new StoredSafetyWarning(
                PrescriptionConstants.WARNING_TYPE_INTERACTION,
                interaction.severity(),
                "Tương tác: %s + %s [%s]".formatted(
                        interaction.ingredientA(), interaction.ingredientB(), interaction.severity()),
                interaction.description(),
                null, null,
                interaction.ingredientA(),
                interaction.ingredientB(),
                interaction.source());
    }

    /**
     * The informational card for a pair of ingredients the interaction service could not check. It keeps the pair
     * but is not an interaction conflict: nothing was found, the pair is simply unverified.
     */
    public static StoredSafetyWarning toUnverifiedInteractionWarning(String ingredientA, String ingredientB) {
        return new StoredSafetyWarning(
                PrescriptionConstants.WARNING_TYPE_INTERACTION_UNVERIFIED,
                PrescriptionConstants.WARNING_SEVERITY_INFO,
                "Chưa xác minh tương tác: %s + %s".formatted(ingredientA, ingredientB),
                ("Không tra cứu được tương tác giữa %s và %s từ RxCheck (dịch vụ không phản hồi hoặc chưa được "
                        + "cấu hình). Vui lòng tự kiểm tra tương tác trước khi khóa đơn.")
                        .formatted(ingredientA, ingredientB),
                null, null,
                ingredientA,
                ingredientB,
                null);
    }

    // ------------------------------------------------------------------
    // Stored snapshot entries -> what the API returns
    // ------------------------------------------------------------------

    /** Every entry as the warning card the API shows, in stored order. */
    public static List<SafetyWarningItem> toWarningItems(List<StoredSafetyWarning> storedWarnings) {
        return storedWarnings.stream()
                .map(stored -> new SafetyWarningItem(
                        stored.warningType(), stored.severity(), stored.title(), stored.message()))
                .toList();
    }

    /** The allergy conflicts behind the cards; entries written before the conflict was stored yield none. */
    public static List<AllergyConflictItem> toAllergyConflicts(List<StoredSafetyWarning> storedWarnings) {
        return storedWarnings.stream()
                .filter(PrescriptionMapper::carriesAllergyConflict)
                .map(stored -> new AllergyConflictItem(stored.activeIngredient(), stored.severity(),
                        stored.clinicalManifestation(), stored.message()))
                .toList();
    }

    /**
     * The interaction conflicts behind the cards. Unverified pairs are not conflicts and are left out, as are
     * entries written before the pair was stored.
     */
    public static List<DdiConflictItem> toDdiConflicts(List<StoredSafetyWarning> storedWarnings) {
        return storedWarnings.stream()
                .filter(PrescriptionMapper::carriesInteractionConflict)
                .map(stored -> new DdiConflictItem(stored.ingredientA(), stored.ingredientB(), stored.severity(),
                        stored.message(), stored.source()))
                .toList();
    }

    private static boolean carriesAllergyConflict(StoredSafetyWarning stored) {
        return PrescriptionConstants.WARNING_TYPE_ALLERGY.equals(stored.warningType())
                && stored.activeIngredient() != null;
    }

    private static boolean carriesInteractionConflict(StoredSafetyWarning stored) {
        return PrescriptionConstants.WARNING_TYPE_INTERACTION.equals(stored.warningType())
                && stored.ingredientA() != null && stored.ingredientB() != null;
    }
}
