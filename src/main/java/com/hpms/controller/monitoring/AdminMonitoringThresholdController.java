package com.hpms.controller.monitoring;

import com.hpms.dto.request.monitoring.UpdateMonitoringThresholdsRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.monitoring.MonitoringThresholdConfigResponse;
import com.hpms.service.monitoring.MonitoringThresholdAdminService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Facility Admin endpoints for reading and updating SPTT vital-sign alert thresholds (D7-03).
 * {@code SecurityConfig} restricts {@code /api/v1/admin/**} to the {@code ADMIN} role.
 */
@RestController
@RequestMapping("/api/v1/admin/monitoring-thresholds")
public class AdminMonitoringThresholdController {

    private final MonitoringThresholdAdminService thresholdAdminService;

    public AdminMonitoringThresholdController(MonitoringThresholdAdminService thresholdAdminService) {
        this.thresholdAdminService = thresholdAdminService;
    }

    @GetMapping
    public ResponseEntity<BaseResponse<MonitoringThresholdConfigResponse>> getConfig() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Cấu hình ngưỡng cảnh báo sinh hiệu SPTT", thresholdAdminService.getConfig()));
    }

    @PutMapping
    public ResponseEntity<BaseResponse<MonitoringThresholdConfigResponse>> updateConfig(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody UpdateMonitoringThresholdsRequest request) {
        MonitoringThresholdConfigResponse updated = thresholdAdminService.updateConfig(request, jwt.getSubject());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Đã cập nhật cấu hình ngưỡng cảnh báo sinh hiệu SPTT", updated));
    }
}
