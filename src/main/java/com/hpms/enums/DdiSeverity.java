package com.hpms.enums;

import java.util.List;

/**
 * Clinical severity classification of a drug-drug interaction (DDI).
 * Stored in {@code drug_interaction.severity} and {@code medication_safety_check.ddi_severity}.
 */
public enum DdiSeverity {

    /** Critical / life-threatening adverse interaction or contraindication. */
    SEVERE(0),

    /** Moderate interaction requiring dosage adjustment, close clinical monitoring, or scheduling separation. */
    MODERATE(1),

    /** Minor interaction with minimal clinical significance; concurrent administration permissible. */
    MILD(2),

    /** No detected interaction between the active pharmaceutical ingredients. */
    NONE(3);

    private static final List<DdiSeverity> SEVERITY_ORDER = List.of(SEVERE, MODERATE, MILD, NONE);

    private final int rank;

    DdiSeverity(int rank) {
        this.rank = rank;
    }

    public int rank() {
        return rank;
    }

    public boolean isSevere() {
        return this == SEVERE;
    }

    public boolean isModerate() {
        return this == MODERATE;
    }

    public boolean isMild() {
        return this == MILD;
    }

    public static DdiSeverity from(String raw) {
        if (raw == null || raw.isBlank()) {
            return NONE;
        }
        String normalized = raw.trim().toUpperCase();
        return switch (normalized) {
            case "SEVERE", "NGHIEMTRONG" -> SEVERE;
            case "MODERATE", "TRUNGBINH" -> MODERATE;
            case "MILD", "NHE" -> MILD;
            case "NONE" -> NONE;
            default -> NONE;
        };
    }
}
