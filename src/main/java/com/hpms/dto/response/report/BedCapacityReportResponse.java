package com.hpms.dto.response.report;

import java.time.Instant;
import java.util.List;

/**
 * UC-REPORT-01B at {@code snapshotAt}. {@code occupancyRate} (percent) and {@code averageStayDays} are null when
 * they cannot be computed (no usable beds, no usable stay): the report never fills in a missing figure.
 * When {@code empty} is true no bed is configured for the scope.
 */
public record BedCapacityReportResponse(
        String department,
        Instant snapshotAt,
        boolean empty,
        int totalBeds,
        BedStatusCounts statusCounts,
        Double occupancyRate,
        Double averageStayDays,
        long stayRecords,
        List<DepartmentCapacity> departments
) {

    public record BedStatusCounts(long available, long occupied, long pendingDisinfection, long maintenance) {
    }

    public record DepartmentCapacity(String departmentCode, String departmentName, int totalBeds,
                                     BedStatusCounts statusCounts, Double occupancyRate) {
    }
}
