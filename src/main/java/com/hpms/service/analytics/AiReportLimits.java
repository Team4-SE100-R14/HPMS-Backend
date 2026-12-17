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

    public static int validateMonthsCount(Integer requestedMonthsCount) {
        int resolvedMonthsCount = requestedMonthsCount == null ? ReportConstants.AI_REPORT_MONTHS : requestedMonthsCount;
        if (resolvedMonthsCount < 1 || resolvedMonthsCount > ReportConstants.AI_REPORT_MAX_MONTHS) {
            throw new AppException(ReportErrorCode.AI_REPORT_CONFIG_INVALID);
        }
        return resolvedMonthsCount;
    }

    public static int validateTopDiseasesLimit(Integer requestedTopDiseases) {
        int resolvedTopDiseases = requestedTopDiseases == null ? ReportConstants.AI_REPORT_TOP_DISEASES : requestedTopDiseases;
        if (resolvedTopDiseases < 1 || resolvedTopDiseases > ReportConstants.AI_REPORT_MAX_TOP_DISEASES) {
            throw new AppException(ReportErrorCode.AI_REPORT_CONFIG_INVALID);
        }
        return resolvedTopDiseases;
    }
}
