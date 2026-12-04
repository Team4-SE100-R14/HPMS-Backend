package com.hpms.dto.response.report;

import java.time.Instant;

/** One stay of a patient in a bed (UC-REPORT-01B history). {@code endTime} is null while the bed is in use. */
public record BedUsageItem(
        String historyId,
        String bedId,
        String roomNumber,
        String departmentCode,
        String inpatientId,
        String patientId,
        Instant startTime,
        Instant endTime,
        String releaseReason
) {
}
