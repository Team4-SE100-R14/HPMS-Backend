package com.hpms.enums;

import java.util.List;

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

    /** The statuses of a visit that is still going on; a patient may have at most one such visit. */
    private static final List<EncounterStatus> OPEN = List.of(WAITING, IN_PROGRESS, AWAITING_LAB);

    /** @return {@code true} when {@code value} is exactly the name of this status */
    public boolean is(String value) {
        return name().equals(value);
    }

    /** @return the names of the statuses of a visit that is not finished, as stored in the database */
    public static List<String> openStatusNames() {
        return OPEN.stream().map(EncounterStatus::name).toList();
    }
}
