package com.hpms.service.inpatient;

import com.hpms.dto.response.inpatient.BedCardResponse.VitalReading;
import com.hpms.enums.BedCardStatus;
import com.hpms.enums.BedStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** What a bed card says: the bed first, then the worst level of the six vital signs. */
class BedCardStatusPolicyTest {

    private static VitalReading reading(String level) {
        return new VitalReading("SPO2", "95", level);
    }

    @Test
    @DisplayName("A bed under maintenance or waiting for disinfection is MAINTENANCE, whatever lies in it")
    void maintenanceWins() {
        assertThat(BedCardStatusPolicy.resolve(BedStatus.MAINTENANCE, false, List.of()))
                .isEqualTo(BedCardStatus.MAINTENANCE);
        assertThat(BedCardStatusPolicy.resolve(BedStatus.PENDING_DISINFECTION, true, List.of(reading("RED"))))
                .isEqualTo(BedCardStatus.MAINTENANCE);
    }

    @Test
    @DisplayName("A bed with nobody in it is EMPTY")
    void emptyBed() {
        assertThat(BedCardStatusPolicy.resolve(BedStatus.AVAILABLE, false, List.of()))
                .isEqualTo(BedCardStatus.EMPTY);
    }

    @Test
    @DisplayName("A red value makes the card CRITICAL even when other values are yellow or missing")
    void redIsCritical() {
        assertThat(BedCardStatusPolicy.resolve(BedStatus.OCCUPIED, true,
                List.of(reading("YELLOW"), reading("MISSING"), reading("RED"), reading("NORMAL"))))
                .isEqualTo(BedCardStatus.CRITICAL);
    }

    @Test
    @DisplayName("A yellow value without a red one is WARNING, even when another value is missing")
    void yellowIsWarning() {
        assertThat(BedCardStatusPolicy.resolve(BedStatus.OCCUPIED, true,
                List.of(reading("NORMAL"), reading("MISSING"), reading("YELLOW"))))
                .isEqualTo(BedCardStatus.WARNING);
    }

    @Test
    @DisplayName("Nothing out of range but a value missing, or no sheet at all, is INCOMPLETE")
    void missingIsIncomplete() {
        assertThat(BedCardStatusPolicy.resolve(BedStatus.OCCUPIED, true,
                List.of(reading("NORMAL"), reading("MISSING")))).isEqualTo(BedCardStatus.INCOMPLETE);
        assertThat(BedCardStatusPolicy.resolve(BedStatus.OCCUPIED, true, List.of()))
                .isEqualTo(BedCardStatus.INCOMPLETE);
    }

    @Test
    @DisplayName("Six values in range are STABLE")
    void allNormalIsStable() {
        assertThat(BedCardStatusPolicy.resolve(BedStatus.OCCUPIED, true,
                List.of(reading("NORMAL"), reading("NORMAL")))).isEqualTo(BedCardStatus.STABLE);
    }

    @Test
    @DisplayName("The cards that need attention come first in the order of the enum")
    void boardOrder() {
        assertThat(BedCardStatus.values()).containsExactly(BedCardStatus.CRITICAL, BedCardStatus.WARNING,
                BedCardStatus.INCOMPLETE, BedCardStatus.STABLE, BedCardStatus.EMPTY, BedCardStatus.MAINTENANCE);
    }
}
