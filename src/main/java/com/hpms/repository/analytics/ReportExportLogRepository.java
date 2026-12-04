package com.hpms.repository.analytics;

import com.hpms.entity.analytics.ReportExportLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReportExportLogRepository extends JpaRepository<ReportExportLog, String> {
}
