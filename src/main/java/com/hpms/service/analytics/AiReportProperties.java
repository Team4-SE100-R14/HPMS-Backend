package com.hpms.service.analytics;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration of the monthly AI report workflow (UC-REPORT-07). Bound from {@code hpms.ai-report.*}.
 *
 * @param webhookUrl        the n8n webhook listener; when blank the AI step is reported unavailable
 * @param webhookToken      bearer token sent to the workflow
 * @param connectTimeoutMs  connection timeout of the webhook call
 * @param readTimeoutMs     read timeout of the webhook call
 * @param cooldownMinutes   how long a manual trigger of the same evaluation month is refused
 */
@ConfigurationProperties(prefix = "hpms.ai-report")
public record AiReportProperties(
        String webhookUrl,
        String webhookToken,
        int connectTimeoutMs,
        int readTimeoutMs,
        int cooldownMinutes
) {
}
