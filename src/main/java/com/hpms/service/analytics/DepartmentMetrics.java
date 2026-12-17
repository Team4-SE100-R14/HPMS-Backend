package com.hpms.service.analytics;

/**
 * De-identified monthly metrics of one department, in the flat shape the data-lake Silver table expects.
 * Only the figures the backend actually tracks are filled; stock-outs and revenue stay 0 until a source exists.
 */
public record DepartmentMetrics(
        String departmentCode,
        long outpatientVisits,
        long inpatientAdmissions,
        long bedCapacity,
        long occupiedBeds,
        double occupancyRatePct
) {
}
