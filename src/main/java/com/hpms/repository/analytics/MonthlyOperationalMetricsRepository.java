package com.hpms.repository.analytics;

import com.hpms.entity.analytics.MonthlyOperationalMetrics;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/** The monthly operational snapshot of UC-REPORT-07, at most one row per report month. */
public interface MonthlyOperationalMetricsRepository extends JpaRepository<MonthlyOperationalMetrics, String> {

    Optional<MonthlyOperationalMetrics> findByReportMonth(String reportMonth);
}
