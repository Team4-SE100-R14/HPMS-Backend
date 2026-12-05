package com.hpms.service.report;

import com.hpms.exception.AppException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportPeriodTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);

    @Test
    @DisplayName("A period that ends today, or on its first day, is valid")
    void valid() {
        assertThat(ReportPeriod.of(TODAY, TODAY, TODAY).end()).isAfter(ReportPeriod.of(TODAY, TODAY, TODAY).start());
        ReportPeriod.of(LocalDate.of(2026, 1, 1), TODAY, TODAY);
    }

    @Test
    @DisplayName("A start date after the end date is refused with RPT_001")
    void startAfterEnd() {
        assertThatThrownBy(() -> ReportPeriod.of(TODAY, TODAY.minusDays(1), TODAY))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getCode()).isEqualTo("RPT_001"));
    }

    @Test
    @DisplayName("An end date after today is refused with RPT_002")
    void endInFuture() {
        assertThatThrownBy(() -> ReportPeriod.of(TODAY, TODAY.plusDays(1), TODAY))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getCode()).isEqualTo("RPT_002"));
    }
}
