package com.hpms.service.analytics;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Where the verified AI reports live, bound from {@code hpms.ai-report.storage.*}.
 *
 * @param bucket            gold bucket that holds {@code reports/}; blank disables the download endpoint
 * @param region            AWS region of that bucket
 * @param presignedUrlTtl   how long a download link stays valid
 */
@ConfigurationProperties(prefix = "hpms.ai-report.storage")
public record AiReportStorageProperties(String bucket, String region, Duration presignedUrlTtl) {
}
