package com.hpms.enums;

import java.time.DayOfWeek;
import java.time.LocalDate;

/**
 * How long a transfer form stands for the health insurance, counted from the day it is signed. Public holidays are
 * not known to the system, so only weekends are skipped.
 */
public enum TransferValidity {
    TEN_WORKING_DAYS,
    ONE_YEAR;

    private static final int WORKING_DAYS = 10;

    /** The last day the form is valid when it is signed on this day. */
    public LocalDate lastDayFrom(LocalDate signedOn) {
        return switch (this) {
            case TEN_WORKING_DAYS -> addWorkingDays(signedOn);
            case ONE_YEAR -> signedOn.plusYears(1);
        };
    }

    private static LocalDate addWorkingDays(LocalDate from) {
        LocalDate day = from;
        int remaining = WORKING_DAYS;
        while (remaining > 0) {
            day = day.plusDays(1);
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) {
                remaining--;
            }
        }
        return day;
    }
}
