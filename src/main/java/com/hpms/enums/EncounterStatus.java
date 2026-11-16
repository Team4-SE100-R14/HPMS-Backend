package com.hpms.enums;

/**
 * Lifecycle of an outpatient encounter (PhieuKham). The enum name is the value stored in
 * {@code clinical_encounter.status}.
 *
 * <pre>WAITING (DangCho) -> IN_PROGRESS (DangKham) -> AWAITING_LAB (ChoKetQuaCLS) -> COMPLETED (HoanTat)</pre>
 *
 * The reception only creates {@link #WAITING} visits.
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
}
