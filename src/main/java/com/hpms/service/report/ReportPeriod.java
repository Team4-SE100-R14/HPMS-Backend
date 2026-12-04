package com.hpms.service.report;

import com.hpms.constant.AccountConstants;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;

import java.time.Instant;
import java.time.LocalDate;

/**
 * The reporting period {@code StartDate <= EndDate <= today} of the use cases, as the half-open range
 * {@code [start, end)} of instants that covers both days entirely in the hospital's time zone.
 */
public record ReportPeriod(LocalDate from, LocalDate to) {

    /**
     * @param today the current date in the hospital's time zone
     * @throws AppException {@code RPT_001} when {@code from} is after {@code to}; {@code RPT_002} when {@code to} is after today
     */
    public static ReportPeriod of(LocalDate from, LocalDate to, LocalDate today) {
        if (from.isAfter(to)) {
            throw new AppException(ReportErrorCode.START_AFTER_END);
        }
        if (to.isAfter(today)) {
            throw new AppException(ReportErrorCode.END_IN_FUTURE);
        }
        return new ReportPeriod(from, to);
    }

    public Instant start() {
        return from.atStartOfDay(AccountConstants.HOSPITAL_ZONE).toInstant();
    }

    /** First instant after the last day. */
    public Instant end() {
        return to.plusDays(1).atStartOfDay(AccountConstants.HOSPITAL_ZONE).toInstant();
    }
}
