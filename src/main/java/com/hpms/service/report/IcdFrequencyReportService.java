package com.hpms.service.report;

import com.hpms.dto.response.report.IcdFrequencyReportResponse;
import com.hpms.enums.AgeGroup;

import java.time.LocalDate;

/** UC-REPORT-02: disease frequency by ICD-10 code. */
public interface IcdFrequencyReportService {

    /**
     * @param gender   {@code MALE}, {@code FEMALE} or {@code OTHER}; null for all
     * @param ageGroup null for all ages
     * @param top      10 or 50
     * @param actorUserId the user who runs the report, named in the audit entry of incomplete coding
     * @throws com.hpms.exception.AppException {@code RPT_001}/{@code RPT_002} for the period, {@code RPT_004} for the filters
     */
    IcdFrequencyReportResponse generate(LocalDate from, LocalDate to, String gender, AgeGroup ageGroup, int top,
                                        String actorUserId);
}
