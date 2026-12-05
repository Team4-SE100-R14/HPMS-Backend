package com.hpms.repository.analytics;

import com.hpms.entity.analytics.MonthlyAiReport;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/** The runs of the monthly AI report (UC-REPORT-07). */
public interface MonthlyAiReportRepository extends JpaRepository<MonthlyAiReport, String> {

    Optional<MonthlyAiReport> findFirstByReportMonthOrderByGeneratedAtDesc(String reportMonth);
}
