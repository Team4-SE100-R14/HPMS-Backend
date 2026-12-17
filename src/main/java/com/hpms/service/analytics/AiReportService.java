package com.hpms.service.analytics;

import com.hpms.dto.request.analytics.AiReportCallbackRequest;
import com.hpms.dto.response.analytics.AiReportCallbackResponse;
import com.hpms.dto.response.analytics.AiReportTriggerResponse;

/** Manual trigger of the monthly AI report (UC-REPORT-07). */
public interface AiReportService {

    /**
     * Records a manual run of the evaluation month with the default options (3 months, 5 diagnoses), enforces the
     * facility cooldown and starts the automation.
     *
     * @param actorUserId the administrator who triggered the run
     * @param month       {@code YYYY-MM}; null or blank means the previous calendar month
     */
    AiReportTriggerResponse trigger(String actorUserId, String month);

    /**
     * Same as {@link #trigger(String, String)} with options chosen by the administrator.
     *
     * @param monthsCount number of months to compare, 1..{@value com.hpms.constant.ReportConstants#AI_REPORT_MAX_MONTHS};
     *                    null keeps the default
     * @param topDiseases number of diagnoses to rank, 1..{@value com.hpms.constant.ReportConstants#AI_REPORT_MAX_TOP_DISEASES};
     *                    null keeps the default
     */
    AiReportTriggerResponse trigger(String actorUserId, String month, Integer monthsCount, Integer topDiseases);

    default AiReportTriggerResponse trigger(String actorUserId, String month, Integer monthsCount, Integer topDiseases,
                                            String compareMonth, Integer compareMonthsCount) {
        return trigger(actorUserId, month, monthsCount, topDiseases);
    }

    /**
     * Applies the pipeline result to an existing run. Idempotent: a run that already reached a terminal status
     * ({@code VERIFIED}/{@code FAILED}) is not overwritten by a late or duplicated callback.
     */
    AiReportCallbackResponse applyResult(String reportId, AiReportCallbackRequest request);
}
