package com.hpms.service.prescription.rxcheck;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Configuration properties for the external RxCheck drug interaction service (UC-PRES-04.4).
 * Bound directly from {@code hpms.rxcheck.*} in application.yml.
 *
 * @param baseUrl           endpoint of the RxCheck service
 * @param apiKey            API key for authorization
 * @param connectTimeoutMs  connection timeout in milliseconds
 * @param readTimeoutMs     how long a whole request may take, in milliseconds
 * @param failureThreshold  failures in a row that open the circuit breaker
 * @param openDuration      how long the open breaker lets no call out
 * @param rateLimitCooldown how long calls pause after RxCheck reported its rate limit
 * @param answerCacheTtl    how long an answer of RxCheck is reused
 */
@ConfigurationProperties(prefix = "hpms.rxcheck")
public record RxCheckProperties(
        String baseUrl,
        String apiKey,
        int connectTimeoutMs,
        int readTimeoutMs,
        @DefaultValue("5") int failureThreshold,
        @DefaultValue("30s") Duration openDuration,
        @DefaultValue("60s") Duration rateLimitCooldown,
        @DefaultValue("24h") Duration answerCacheTtl
) {}
