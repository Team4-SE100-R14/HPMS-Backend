package com.hpms.service.analytics.impl;

import com.hpms.service.analytics.AiReportDispatch;
import com.hpms.service.analytics.AiReportDispatcher;
import com.hpms.service.analytics.AiReportProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Calls the n8n webhook listener of UC-REPORT-07 with the de-identified monthly metrics.
 * A missing configuration, a timeout or an HTTP error never fails the administrator's request: the run is already
 * recorded and the caller answers with the SRS fallback notice, so the standard statistical report can still be sent.
 */
@Service
public class HttpAiReportDispatcher implements AiReportDispatcher {

    private static final Logger log = LoggerFactory.getLogger(HttpAiReportDispatcher.class);
    private static final int DEFAULT_CONNECT_TIMEOUT_MS = 3000;
    private static final int DEFAULT_READ_TIMEOUT_MS = 10000;

    private final AiReportProperties reportProperties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Autowired
    public HttpAiReportDispatcher(AiReportProperties reportProperties, ObjectMapper objectMapper) {
        this(reportProperties, objectMapper, HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(reportProperties.connectTimeoutMs() <= 0
                        ? DEFAULT_CONNECT_TIMEOUT_MS : reportProperties.connectTimeoutMs()))
                .build());
    }

    /** Constructor allowing a custom client in tests. */
    public HttpAiReportDispatcher(AiReportProperties reportProperties, ObjectMapper objectMapper, HttpClient httpClient) {
        this.reportProperties = reportProperties;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
    }

    @Override
    public boolean dispatch(AiReportDispatch dispatch) {
        if (reportProperties.webhookUrl() == null || reportProperties.webhookUrl().isBlank()) {
            log.warn("AI report webhook is not configured; run {} is recorded without an AI summary", dispatch.reportId());
            return false;
        }
        try {
            HttpResponse<Void> response = httpClient.send(
                    buildWebhookRequest(dispatch), HttpResponse.BodyHandlers.discarding());
            boolean isSuccessStatus = response.statusCode() >= 200 && response.statusCode() < 300;
            if (isSuccessStatus) {
                return true;
            }
            log.warn("AI report webhook answered HTTP {} for run {}", response.statusCode(), dispatch.reportId());
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            log.warn("AI report webhook call for run {} was interrupted", dispatch.reportId());
            return false;
        } catch (Exception failure) {
            log.warn("AI report webhook call for run {} failed: {}", dispatch.reportId(), failure.getMessage());
            return false;
        }
    }

    private HttpRequest buildWebhookRequest(AiReportDispatch dispatch) {
        String bearerToken = reportProperties.webhookToken();
        int readTimeoutMs = reportProperties.readTimeoutMs() <= 0
                ? DEFAULT_READ_TIMEOUT_MS
                : reportProperties.readTimeoutMs();
        HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                .uri(URI.create(reportProperties.webhookUrl().strip()))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .timeout(Duration.ofMillis(readTimeoutMs))
                .POST(HttpRequest.BodyPublishers.ofString(serializeWebhookPayload(dispatch)));
        if (bearerToken != null && !bearerToken.isBlank()) {
            requestBuilder.header("Authorization", "Bearer " + bearerToken.strip());
        }
        return requestBuilder.build();
    }

    private String serializeWebhookPayload(AiReportDispatch dispatch) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("reportId", dispatch.reportId());
        payload.put("reportMonth", dispatch.reportMonth());
        payload.put("monthsCount", dispatch.monthsCount());
        if (dispatch.compareMonth() != null && !dispatch.compareMonth().isBlank()) {
            payload.put("compareMonth", dispatch.compareMonth());
            payload.put("compareMonthsCount",
                    dispatch.compareMonthsCount() != null ? dispatch.compareMonthsCount() : dispatch.monthsCount());
        }
        payload.put("comparisonPeriod", dispatch.comparisonPeriod());
        payload.put("generatedAt", dispatch.generatedAt().toString());
        payload.put("triggerMode", dispatch.triggerMode());
        payload.put("months", dispatch.metrics().months());
        if (dispatch.recipientEmails() != null && !dispatch.recipientEmails().isEmpty()) {
            payload.put("recipientEmails", dispatch.recipientEmails());
        }
        if (dispatch.telegramChatIds() != null && !dispatch.telegramChatIds().isEmpty()) {
            payload.put("telegramChatIds", dispatch.telegramChatIds());
        }
        return objectMapper.writeValueAsString(payload);
    }
}
