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
 * Diagram 3 of {@code HPMS-7. State Machine Diagram.svg}. An encounter goes to {@code AWAITING_LAB} when a
 * paraclinical order is placed ("Chỉ định cận lâm sàng") and back to {@code IN_PROGRESS} when that order has all its
 * results <b>and</b> the doctor confirms reading them ("Có kết quả CLS &amp; Bác sĩ đọc kết quả"). It may go round this
 * loop as many times as more tests come up, one order at a time. Only from {@code IN_PROGRESS} can the doctor place a
 * further order or sign the encounter off.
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
