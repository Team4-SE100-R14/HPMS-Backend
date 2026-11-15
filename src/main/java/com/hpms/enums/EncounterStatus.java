package com.hpms.enums;

import java.util.Set;

/**
 * Lifecycle of an outpatient encounter (PhieuKham). The enum name is the value stored in
 * {@code clinical_encounter.status}.
 *
 * <pre>WAITING (DangCho) -> IN_PROGRESS (DangKham) -> AWAITING_LAB (ChoKetQuaCLS) -> COMPLETED (HoanTat)</pre>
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
