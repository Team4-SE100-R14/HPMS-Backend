package com.hpms.dto.response.analytics;

/**
 * Short-lived download link of a verified AI report.
 *
 * @param url              presigned S3 URL
 * @param expiresInSeconds how long the URL stays valid
 */
public record AiReportDownloadResponse(String url, long expiresInSeconds) {
}
