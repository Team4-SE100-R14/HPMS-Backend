package com.hpms.dto.response.analytics;

/**
 * Answer of the pipeline callback endpoint.
 *
 * @param updated whether this call changed the row; false when the run already reached a terminal status
 * @param reportId the recorded run
 * @param status the status the row has after the call
 */
public record AiReportCallbackResponse(boolean updated, String reportId, String status) {
}
