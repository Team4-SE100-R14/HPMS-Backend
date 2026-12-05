package com.hpms.service.analytics;

import com.hpms.constant.ReportConstants;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;

/**
 * Validates the two options an administrator chooses for a monthly AI report: how many months to compare
 * (1..{@value ReportConstants#AI_REPORT_MAX_MONTHS}) and how many diagnoses to rank
 * (1..{@value ReportConstants#AI_REPORT_MAX_TOP_DISEASES}). A missing option keeps the SRS default.
 */
public final class AiReportLimits {

    private AiReportLimits() {
    }

    public static int monthsCount(Integer requested) {
        int value = requested == null ? ReportConstants.AI_REPORT_MONTHS : requested;
        if (value < 1 || value > ReportConstants.AI_REPORT_MAX_MONTHS) {
            throw new AppException(ReportErrorCode.AI_REPORT_CONFIG_INVALID);
        }
        return value;
    }

    public static int topDiseases(Integer requested) {
        int value = requested == null ? ReportConstants.AI_REPORT_TOP_DISEASES : requested;
        if (value < 1 || value > ReportConstants.AI_REPORT_MAX_TOP_DISEASES) {
            throw new AppException(ReportErrorCode.AI_REPORT_CONFIG_INVALID);
        }
        return value;
    }
}
