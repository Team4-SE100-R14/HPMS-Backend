package com.hpms.controller.analytics;

import com.hpms.dto.request.analytics.AiReportCallbackRequest;
import com.hpms.dto.response.analytics.AiReportCallbackResponse;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.service.analytics.AiReportService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Machine-to-machine callback of the AWS monthly-report pipeline (UC-REPORT-07).
 *
 * <p>Step Functions posts the verified (or failed) result so the backend row moves from {@code PENDING} to a terminal
 * status. It authenticates with a shared secret in {@value #TOKEN_HEADER}, not a user JWT, and is idempotent: a
 * duplicated or late callback never overwrites an outcome that is already recorded.
 */
@RestController
@RequestMapping("/api/v1/analytics/ai-report")
public class AiReportCallbackController {

    static final String TOKEN_HEADER = "X-HPMS-Pipeline-Token";

    private final AiReportService aiReportService;
    private final String callbackToken;

    public AiReportCallbackController(AiReportService aiReportService,
                                      @Value("${hpms.analytics.callback.token:}") String callbackToken) {
        this.aiReportService = aiReportService;
        this.callbackToken = callbackToken;
    }

    @PostMapping("/{reportId}/callback")
    public ResponseEntity<Map<String, Object>> callback(
            @PathVariable String reportId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody(required = false) AiReportCallbackRequest request) {
        if (!matches(callbackToken, token)) {
            throw new AppException(ReportErrorCode.AI_REPORT_CALLBACK_UNAUTHORIZED);
        }

        AiReportCallbackResponse result = aiReportService.applyResult(reportId, request);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("updated", result.updated());
        body.put("reportId", result.reportId());
        body.put("status", result.status());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(body);
    }

    /** Constant-time comparison; a blank configured token refuses every call. */
    private static boolean matches(String expected, String provided) {
        if (expected == null || expected.isBlank() || provided == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), provided.getBytes(StandardCharsets.UTF_8));
    }
}
