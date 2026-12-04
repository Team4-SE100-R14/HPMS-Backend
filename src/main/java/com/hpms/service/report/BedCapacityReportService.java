package com.hpms.service.report;

import com.hpms.dto.response.report.BedCapacityReportResponse;
import com.hpms.dto.response.report.BedUsageItem;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** UC-REPORT-01B: bed capacity, occupancy and bed usage history. */
public interface BedCapacityReportService {

    /**
     * @param department an inpatient department code, or {@code ALL} (also when blank) for the whole hospital
     * @throws com.hpms.exception.AppException {@code RPT_003} when the department is not an inpatient department
     */
    BedCapacityReportResponse generate(String department);

    /** Bed stays of the scope, newest first. Same department rule as {@link #generate}. */
    Page<BedUsageItem> usageHistory(String department, Pageable pageable);
}
