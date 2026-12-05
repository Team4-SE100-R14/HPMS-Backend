package com.hpms.enums;

import java.time.ZonedDateTime;

/** How UC-REPORT-03 groups the measurements of a vital sign over time. */
public enum VitalResolution {
    MONTH,
    QUARTER,
    YEAR;

    /** The label of the period that holds {@code time}: {@code 2026-03}, {@code 2026-Q1} or {@code 2026}. */
    public String labelOf(ZonedDateTime time) {
        return switch (this) {
            case MONTH -> "%d-%02d".formatted(time.getYear(), time.getMonthValue());
            case QUARTER -> "%d-Q%d".formatted(time.getYear(), (time.getMonthValue() - 1) / 3 + 1);
            case YEAR -> String.valueOf(time.getYear());
        };
    }
}
