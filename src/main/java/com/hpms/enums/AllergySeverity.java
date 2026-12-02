package com.hpms.enums;

import java.util.List;

/**
 * Severity of a patient's pharmaceutical allergen sensitivity.
 * Stored in {@code drug_allergy_history.severity} and validated by {@code chk_drug_allergy_severity}.
 */
public enum AllergySeverity {

    /** Life-threatening acute hypersensitivity reaction. */
    ANAPHYLAXIS(0),

    /** Severe allergic reaction requiring urgent medical attention. */
    SEVERE(1),

    /** Moderate reaction causing noticeable discomfort or symptoms. */
    MODERATE(2),

    /** Mild reaction with minimal symptoms. */
    MILD(3);

    private static final List<AllergySeverity> SEVERITY_ORDER = List.of(ANAPHYLAXIS, SEVERE, MODERATE, MILD);

    private final int rank;

    AllergySeverity(int rank) {
        this.rank = rank;
    }

    public int rank() {
        return rank;
    }

    /**
     * Resolves the sort rank for a severity name (most severe first).
     * Any unknown or null severity goes last.
     */
    public static int rankOf(String severity) {
        if (severity == null) {
            return SEVERITY_ORDER.size();
        }
        for (AllergySeverity s : SEVERITY_ORDER) {
            if (s.name().equalsIgnoreCase(severity)) {
                return s.rank;
            }
        }
        return SEVERITY_ORDER.size();
    }

    /**
     * @return {@code true} when {@code value} matches the name of this severity (case-insensitive)
     */
    public boolean is(String value) {
        return name().equalsIgnoreCase(value);
    }
}
