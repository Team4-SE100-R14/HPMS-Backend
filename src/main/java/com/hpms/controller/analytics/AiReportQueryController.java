package com.hpms.controller.analytics;

import com.hpms.constant.ReportConstants;
import com.hpms.dto.response.analytics.AiReportDetailResponse;
import com.hpms.dto.response.analytics.AiReportDownloadResponse;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.service.analytics.AiReportQueryService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read side of UC-REPORT-07 for the administrator console: the latest run of a month, one run by id, and a fresh
 * download link for the verified report.
 */
@RestController
@RequestMapping("/api/v1/analytics/ai-report")
@PreAuthorize(ReportConstants.ADMIN_ONLY)
public class AiReportQueryController {

    private final AiReportQueryService queryService;

    public AiReportQueryController(AiReportQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    public ResponseEntity<BaseResponse<AiReportDetailResponse>> latest(
            @RequestParam String month) {
        return noStore(queryService.findByMonth(month));
    }

    @GetMapping("/{reportId}")
    public ResponseEntity<BaseResponse<AiReportDetailResponse>> byId(@PathVariable String reportId) {
        return noStore(queryService.findById(reportId));
    }

    @GetMapping("/{reportId}/download")
    public ResponseEntity<BaseResponse<AiReportDownloadResponse>> download(@PathVariable String reportId) {
        return noStore(queryService.download(reportId));
    }

    private static <T> ResponseEntity<BaseResponse<T>> noStore(T body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok(body));
    }
}
