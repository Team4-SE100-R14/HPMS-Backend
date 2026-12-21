package com.hpms.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class TransferValidityTest {

    private static final LocalDate FRIDAY = LocalDate.of(2026, 12, 18);

    @Test
    @DisplayName("Ten working days skip the weekends and do not count the day of the signature")
    void tenWorkingDays() {
        assertThat(TransferValidity.TEN_WORKING_DAYS.lastDayFrom(FRIDAY)).isEqualTo(LocalDate.of(2027, 1, 1));
        assertThat(TransferValidity.TEN_WORKING_DAYS.lastDayFrom(LocalDate.of(2026, 12, 19)))
                .isEqualTo(LocalDate.of(2027, 1, 1));
    }

    @Test
    @DisplayName("One year ends on the same day of the next year")
    void oneYear() {
        assertThat(TransferValidity.ONE_YEAR.lastDayFrom(FRIDAY)).isEqualTo(LocalDate.of(2027, 12, 18));
    }
}
