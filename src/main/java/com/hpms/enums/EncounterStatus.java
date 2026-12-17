package com.hpms.enums;

import com.hpms.constant.ClinicalConstants;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Lifecycle of an outpatient encounter (PhieuKham). The enum name is the value stored in
 * {@code clinical_encounter.status}.
 *
 * <pre>
 * WAITING (ChoKham) -> IN_PROGRESS (DangKham) <-> AWAITING_LAB (ChoKetQuaCLS)
 *                       IN_PROGRESS -> COMPLETED (HoanTat)
 * </pre>
 * The reception only creates {@link #WAITING} visits. As in the PhieuKham state machine diagram (diagram 3 of {@code HPMS-7. State Machine Diagram.svg}). After lab
 * results the doctor is back in {@code IN_PROGRESS}, so {@code COMPLETED} is reached from there only.
 * {@link #canMoveTo} is the one copy of these rules in the code; the database enforces the same with a trigger. The
 * 24-hour auto-lock (REQ-EXAM-06) is the one other way to {@code COMPLETED} and is handled by that job, not by this
 * table.
 *
 * <p>The paraclinical flow uses the {@code IN_PROGRESS <-> AWAITING_LAB} loop. An encounter goes to
 * {@code AWAITING_LAB} when a paraclinical order is placed ("Chỉ định cận lâm sàng") and back to {@code IN_PROGRESS}
 * when that order has all its results <b>and</b> the doctor confirms reading them ("Có kết quả CLS &amp; Bác sĩ đọc
 * kết quả"). It may go round this loop as many times as more tests come up, one order at a time. Only from
 * {@code IN_PROGRESS} can the doctor place a further order or sign the encounter off.
 */
public enum EncounterStatus {
    WAITING,
    IN_PROGRESS,
    AWAITING_LAB,
    COMPLETED;

    /** The statuses of a visit that is still going on; a patient may have at most one such visit. */
    private static final List<EncounterStatus> OPEN = List.of(WAITING, IN_PROGRESS, AWAITING_LAB);

    /** @return {@code true} when the state machine allows moving from this status to {@code next} */
    public boolean canMoveTo(EncounterStatus next) {
        return switch (this) {
            case WAITING -> next == IN_PROGRESS;
            case IN_PROGRESS -> next == AWAITING_LAB || next == COMPLETED;
            case AWAITING_LAB -> next == IN_PROGRESS;
            case COMPLETED -> false;
        };
    }

    /** @return the status named {@code value}, empty when it is none of them */
    public static Optional<EncounterStatus> of(String value) {
        return Arrays.stream(values()).filter(status -> status.is(value)).findFirst();
    }

    /** @return {@code true} when {@code value} is exactly the name of this status */
    public boolean is(String value) {
        return name().equals(value);
    }

    /**
     * The status an answer of the API carries. It is the stored one, except that a visit the 24-hour job closed, stored
     * as {@link #COMPLETED} like one the doctor signed, is told apart as {@link ClinicalConstants#AUTO_LOCKED_STATUS}.
     */
    public static String reportedStatus(String storedStatus, String closureNote) {
        return COMPLETED.is(storedStatus) && ClinicalConstants.AUTO_LOCK_NOTE.equals(closureNote)
                ? ClinicalConstants.AUTO_LOCKED_STATUS : storedStatus;
    }

    /** @return the names of the statuses of a visit that is not finished, as stored in the database */
    public static List<String> openStatusNames() {
        return OPEN.stream().map(EncounterStatus::name).toList();
    }

    /**
     * @return the names of the statuses in which a doctor is treating the patient now (not waiting, not
     *         completed), the form a repository query compares against the stored column
     */
    public static Set<String> activeNames() {
        return Set.of(IN_PROGRESS.name(), AWAITING_LAB.name());
    }
}
