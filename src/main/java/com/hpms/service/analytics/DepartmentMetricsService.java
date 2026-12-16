package com.hpms.service.analytics;

import java.time.YearMonth;
import java.util.List;

/** Aggregates the monthly operational metrics per department for the data-lake extraction feed. */
public interface DepartmentMetricsService {

    /**
     * @return one row per active department that had activity or beds in the month, ordered by department code
     */
    List<DepartmentMetrics> generate(YearMonth month);
}
