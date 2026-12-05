package com.hpms.service.report;

import com.hpms.dto.response.report.PatientVolumeReportResponse;
import com.hpms.enums.ReportAggregation;

import java.time.LocalDate;

/** UC-REPORT-01A: patient intake and volume statistics. */
public interface PatientVolumeReportService {

    /**
     * @throws com.hpms.exception.AppException {@code RPT_001} or {@code RPT_002} for an invalid period
     */
    PatientVolumeReportResponse generate(LocalDate from, LocalDate to, ReportAggregation mode);
}
