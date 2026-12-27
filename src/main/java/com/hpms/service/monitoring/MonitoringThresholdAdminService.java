package com.hpms.service.monitoring;

import com.hpms.dto.request.monitoring.UpdateMonitoringThresholdsRequest;
import com.hpms.dto.response.monitoring.MonitoringThresholdConfigResponse;

/**
 * Facility Admin management of SPTT vital-sign alert thresholds and suppression settings (D7-03).
 */
public interface MonitoringThresholdAdminService {

    MonitoringThresholdConfigResponse getConfig();

    MonitoringThresholdConfigResponse updateConfig(UpdateMonitoringThresholdsRequest request, String actorUserId);
}
