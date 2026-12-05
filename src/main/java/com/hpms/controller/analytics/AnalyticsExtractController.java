package com.hpms.controller.analytics;

import com.hpms.constant.AccountConstants;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.service.analytics.ExtractProperties;
import com.hpms.service.analytics.IncrementalMetricsService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only extraction feed of UC-REPORT-07 consumed by the AWS {@code incremental_extract} Lambda.
 *
 * <p>It is a machine-to-machine endpoint, not a user one: the caller proves itself with the shared secret in
 * {@value #TOKEN_HEADER} instead of a user JWT, so it is permitted at the security-chain level and validated here.
 * The payload is de-identified hospital-level aggregates only, in the flat snake_case shape of the Silver table.
 */
@RestController
@RequestMapping("/api/v1/analytics")
public class AnalyticsExtractController {

    static final String TOKEN_HEADER = "X-HPMS-Extract-Token";

    private final IncrementalMetricsService metricsService;
    private final ExtractProperties properties;

    public AnalyticsExtractController(IncrementalMetricsService metricsService, ExtractProperties properties) {
        this.metricsService = metricsService;
        this.properties = properties;
    }

    @GetMapping("/incremental")
    public ResponseEntity<Map<String, Object>> incremental(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestParam(required = false) String since) {
        if (!matches(properties.token(), token)) {
            throw new AppException(ReportErrorCode.EXTRACT_UNAUTHORIZED);
        }

        List<Map<String, Object>> records = metricsService.extract(parseSince(since));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("generatedAt", Instant.now().toString());
        body.put("records", records);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(body);
    }

    /** Constant-time comparison, and a blank configured token refuses everyone. */
    private static boolean matches(String expected, String provided) {
        if (expected == null || expected.isBlank() || provided == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), provided.getBytes(StandardCharsets.UTF_8));
    }

    /** Accepts an ISO instant, an ISO offset date-time, or a plain {@code yyyy-MM-dd} hospital-local date. */
    private static Instant parseSince(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.strip();
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ignored) {
            // try the next accepted shape
        }
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException ignored) {
            // try the next accepted shape
        }
        try {
            return LocalDate.parse(value).atStartOfDay(AccountConstants.HOSPITAL_ZONE).toInstant();
        } catch (DateTimeParseException malformed) {
            throw new AppException(ReportErrorCode.INVALID_FILTER);
        }
    }
}
