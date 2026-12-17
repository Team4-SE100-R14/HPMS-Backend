package com.hpms.service.analytics;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration of the read-only analytics extraction endpoint ({@code GET /api/v1/analytics/incremental})
 * that the AWS {@code incremental_extract} Lambda calls to land data in the Bronze layer.
 *
 * @param token shared secret the Lambda sends in the {@code X-HPMS-Extract-Token} header; when blank the endpoint
 *              refuses every call, so an unconfigured deployment never exposes operational metrics
 */
@ConfigurationProperties(prefix = "hpms.analytics.extract")
public record ExtractProperties(String token) {
}
