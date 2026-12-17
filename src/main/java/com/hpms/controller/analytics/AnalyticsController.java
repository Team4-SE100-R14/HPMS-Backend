package com.hpms.controller.analytics;

import com.hpms.constant.ReportConstants;
import com.hpms.dto.request.analytics.AiReportRecipientRequest;
import com.hpms.dto.response.analytics.AiReportRecipientResponse;
import com.hpms.dto.response.analytics.AiReportTriggerResponse;
import com.hpms.dto.response.analytics.MonthlyMetricsReportResponse;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.service.analytics.AiReportRecipientService;
import com.hpms.service.analytics.AiReportService;
import com.hpms.service.analytics.MonthlyMetricsService;
import com.hpms.service.encounter.Caller;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/**
 * Monthly analytics, AI report trigger, and delivery recipient configuration (UC-REPORT-07), for administrators only.
 */
@RestController
@RequestMapping("/api/v1/analytics")
@PreAuthorize(ReportConstants.ADMIN_ONLY)
public class AnalyticsController {

    private final MonthlyMetricsService monthlyMetricsService;
    private final AiReportService aiReportService;
    private final AiReportRecipientService recipientService;

    public AnalyticsController(MonthlyMetricsService monthlyMetricsService,
                               AiReportService aiReportService,
                               AiReportRecipientService recipientService) {
        this.monthlyMetricsService = monthlyMetricsService;
        this.aiReportService = aiReportService;
        this.recipientService = recipientService;
    }

    @GetMapping("/monthly-data")
    public ResponseEntity<BaseResponse<MonthlyMetricsReportResponse>> monthlyData(
            @RequestParam(required = false) List<String> months,
            @RequestParam(required = false) Integer topDiseases) {
        MonthlyMetricsReportResponse metricsReport = topDiseases == null
                ? monthlyMetricsService.generate(months)
                : monthlyMetricsService.generate(months, topDiseases);
        return okNoStore(BaseResponse.ok(metricsReport));
    }

    @PostMapping("/ai-report/trigger")
    public ResponseEntity<BaseResponse<AiReportTriggerResponse>> trigger(
            Caller caller,
            @RequestParam(required = false) String month,
            @RequestParam(required = false) Integer monthsCount,
            @RequestParam(required = false) Integer topDiseases,
            @RequestParam(required = false) String compareMonth,
            @RequestParam(required = false) Integer compareMonthsCount) {
        AiReportTriggerResponse triggerResponse;
        if (compareMonth != null || compareMonthsCount != null) {
            triggerResponse = aiReportService.trigger(caller.userId(), month, monthsCount, topDiseases,
                    compareMonth, compareMonthsCount);
        } else if (monthsCount == null && topDiseases == null) {
            triggerResponse = aiReportService.trigger(caller.userId(), month);
        } else {
            triggerResponse = aiReportService.trigger(caller.userId(), month, monthsCount, topDiseases);
        }
        BaseResponse<AiReportTriggerResponse> responseBody = new BaseResponse<>(Instant.now(),
                HttpStatus.ACCEPTED.value(), true, null, triggerResponse.message(), triggerResponse, null);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(responseBody);
    }

    @GetMapping("/ai-report/recipients")
    public ResponseEntity<BaseResponse<List<AiReportRecipientResponse>>> listRecipients() {
        return okNoStore(BaseResponse.ok(recipientService.listAll()));
    }

    @PostMapping("/ai-report/recipients")
    public ResponseEntity<BaseResponse<AiReportRecipientResponse>> createRecipient(
            Caller caller,
            @Valid @RequestBody AiReportRecipientRequest request) {
        AiReportRecipientResponse createdRecipient = recipientService.create(caller.userId(), request);
        BaseResponse<AiReportRecipientResponse> responseBody = new BaseResponse<>(Instant.now(),
                HttpStatus.CREATED.value(), true, null, "AI report recipient created.", createdRecipient, null);
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(responseBody);
    }

    @PutMapping("/ai-report/recipients/{recipientId}")
    public ResponseEntity<BaseResponse<AiReportRecipientResponse>> updateRecipient(
            Caller caller,
            @PathVariable String recipientId,
            @Valid @RequestBody AiReportRecipientRequest request) {
        return okNoStore(BaseResponse.ok(recipientService.update(caller.userId(), recipientId, request)));
    }

    @DeleteMapping("/ai-report/recipients/{recipientId}")
    public ResponseEntity<BaseResponse<Void>> deleteRecipient(
            Caller caller,
            @PathVariable String recipientId) {
        recipientService.delete(caller.userId(), recipientId);
        return okNoStore(BaseResponse.ok(null));
    }

    private static <T> ResponseEntity<T> okNoStore(T responseBody) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(responseBody);
    }
}
