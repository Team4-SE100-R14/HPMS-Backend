package com.hpms.controller.analytics;

import com.hpms.constant.ReportConstants;
import com.hpms.dto.response.analytics.AiReportTriggerResponse;
import com.hpms.dto.response.analytics.MonthlyMetricsReportResponse;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.service.analytics.AiReportService;
import com.hpms.service.analytics.MonthlyMetricsService;
import com.hpms.service.encounter.Caller;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/**
 * Monthly analytics and the AI report trigger (UC-REPORT-07), for administrators only.
 *
 * <p>{@code GET /monthly-data} is what the automation reads: the de-identified metrics of the requested months
 * (1..12, default 3) with a diagnosis ranking of {@code topDiseases} entries (1..15, default 5).
 * {@code POST /ai-report/trigger} is the on-demand branch of the workflow and accepts the same two options;
 * the scheduled branch is the EventBridge/n8n daemon.
 * Nothing is cacheable.
 */
@RestController
@RequestMapping("/api/v1/analytics")
@PreAuthorize(ReportConstants.ADMIN_ONLY)
public class AnalyticsController {

    private final MonthlyMetricsService metricsService;
    private final AiReportService aiReportService;

    public AnalyticsController(MonthlyMetricsService metricsService, AiReportService aiReportService) {
        this.metricsService = metricsService;
        this.aiReportService = aiReportService;
    }

    @GetMapping("/monthly-data")
    public ResponseEntity<BaseResponse<MonthlyMetricsReportResponse>> monthlyData(
            @RequestParam(required = false) List<String> months,
            @RequestParam(required = false) Integer topDiseases) {
        MonthlyMetricsReportResponse report = topDiseases == null
                ? metricsService.generate(months)
                : metricsService.generate(months, topDiseases);
        return noStore(BaseResponse.ok(report));
    }

    @PostMapping("/ai-report/trigger")
    public ResponseEntity<BaseResponse<AiReportTriggerResponse>> trigger(
            Caller caller,
            @RequestParam(required = false) String month,
            @RequestParam(required = false) Integer monthsCount,
            @RequestParam(required = false) Integer topDiseases) {
        AiReportTriggerResponse report = monthsCount == null && topDiseases == null
                ? aiReportService.trigger(caller.userId(), month)
                : aiReportService.trigger(caller.userId(), month, monthsCount, topDiseases);
        BaseResponse<AiReportTriggerResponse> body = new BaseResponse<>(Instant.now(),
                HttpStatus.ACCEPTED.value(), true, null, report.message(), report, null);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(body);
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(body);
    }
}
