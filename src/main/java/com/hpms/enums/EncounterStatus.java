package com.hpms.enums;

import java.util.Set;

/**
 * Lifecycle of an outpatient encounter (PhieuKham). The enum name is the value stored in
 * {@code clinical_encounter.status}.
 *
 * <pre>
 * WAITING (ChoKham) -> IN_PROGRESS (DangKham) -> COMPLETED (HoanTat)
 *                      IN_PROGRESS <-> AWAITING_LAB (ChoKetQuaCLS)
 * </pre>
 *
 * Diagram 3 of {@code HPMS-7. State Machine Diagram.svg}. An encounter goes to {@code AWAITING_LAB} when its
 * paraclinical order is placed and back to {@code IN_PROGRESS} when the order is complete; only from
 * {@code IN_PROGRESS} can the doctor sign it off. The diagram lets the encounter go through that loop several times,
 * while REQ-PARAC-01 allows one order per encounter, so today it goes through it at most once (see the issue 19
 * report).
 */
public enum EncounterStatus {
    WAITING,
    IN_PROGRESS,
    AWAITING_LAB,
    COMPLETED;

    /** @return {@code true} when {@code value} is exactly the name of this status */
    public boolean is(String value) {
        return name().equals(value);
    }

    /**
     * @return the names of the statuses in which a doctor is treating the patient now (not waiting, not
     *         completed), the form a repository query compares against the stored column
     */
    public static Set<String> activeNames() {
        return Set.of(IN_PROGRESS.name(), AWAITING_LAB.name());
    }
}
