package com.hpms.service.prescription.rxcheck;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for the external RxCheck drug interaction service (UC-PRES-04.4).
 * Bound directly from {@code hpms.rxcheck.*} in application.yml.
 *
 * @param baseUrl          endpoint of the RxCheck service
 * @param apiKey           API key for authorization
 * @param connectTimeoutMs connection timeout in milliseconds
 * @param readTimeoutMs    read timeout in milliseconds
 */
@ConfigurationProperties(prefix = "hpms.rxcheck")
public record RxCheckProperties(
        String baseUrl,
        String apiKey,
        int connectTimeoutMs,
        int readTimeoutMs
) {}
