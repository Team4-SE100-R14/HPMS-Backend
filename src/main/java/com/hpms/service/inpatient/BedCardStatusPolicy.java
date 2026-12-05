package com.hpms.service.inpatient;

import com.hpms.dto.response.inpatient.BedCardResponse.VitalReading;
import com.hpms.enums.BedCardStatus;
import com.hpms.enums.BedStatus;
import com.hpms.enums.VitalLevel;

import java.util.List;

/** Decides what a bed card says from the status of the bed and the levels of the latest vital signs. */
public final class BedCardStatusPolicy {

    private BedCardStatusPolicy() {
    }

    /**
     * The status of the card.
     *
     * @param bedStatus  the status of the bed
     * @param hasPatient whether a patient is under treatment in the bed
     * @param readings   the six parameters of the newest valid sheet, empty when the bed has no patient
     */
    public static BedCardStatus resolve(BedStatus bedStatus, boolean hasPatient, List<VitalReading> readings) {
        if (bedStatus.onBoard() == BedStatus.MAINTENANCE) {
            return BedCardStatus.MAINTENANCE;
        }
        if (!hasPatient) {
            return BedCardStatus.EMPTY;
        }
        if (anyAt(readings, VitalLevel.RED)) {
            return BedCardStatus.CRITICAL;
        }
        if (anyAt(readings, VitalLevel.YELLOW)) {
            return BedCardStatus.WARNING;
        }
        if (readings.isEmpty() || anyAt(readings, VitalLevel.MISSING)) {
            return BedCardStatus.INCOMPLETE;
        }
        return BedCardStatus.STABLE;
    }

    private static boolean anyAt(List<VitalReading> readings, VitalLevel level) {
        return readings.stream().anyMatch(reading -> level.name().equals(reading.level()));
    }
}
