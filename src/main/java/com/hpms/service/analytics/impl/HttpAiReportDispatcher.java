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

    private final AiReportProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Autowired
    public HttpAiReportDispatcher(AiReportProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.connectTimeoutMs() <= 0
                        ? DEFAULT_CONNECT_TIMEOUT_MS : properties.connectTimeoutMs()))
                .build());
    }

    /** Constructor allowing a custom client in tests. */
    public HttpAiReportDispatcher(AiReportProperties properties, ObjectMapper objectMapper, HttpClient httpClient) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
    }

    @Override
    public boolean dispatch(AiReportDispatch dispatch) {
        if (properties.webhookUrl() == null || properties.webhookUrl().isBlank()) {
            log.warn("AI report webhook is not configured; run {} is recorded without an AI summary", dispatch.reportId());
            return false;
        }
        try {
            HttpResponse<Void> response = httpClient.send(request(dispatch), HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() / 100 == 2) {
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

    private HttpRequest request(AiReportDispatch dispatch) {
        String token = properties.webhookToken();
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create(properties.webhookUrl().strip()))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .timeout(Duration.ofMillis(properties.readTimeoutMs() <= 0 ? DEFAULT_READ_TIMEOUT_MS
                        : properties.readTimeoutMs()))
                .POST(HttpRequest.BodyPublishers.ofString(body(dispatch)));
        if (token != null && !token.isBlank()) {
            request.header("Authorization", "Bearer " + token.strip());
        }
        return request.build();
    }

    private String body(AiReportDispatch dispatch) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("reportId", dispatch.reportId());
        body.put("reportMonth", dispatch.reportMonth());
        body.put("monthsCount", dispatch.monthsCount());
        if (dispatch.compareMonth() != null && !dispatch.compareMonth().isBlank()) {
            body.put("compareMonth", dispatch.compareMonth());
            body.put("compareMonthsCount",
                    dispatch.compareMonthsCount() != null ? dispatch.compareMonthsCount() : dispatch.monthsCount());
        }
        body.put("comparisonPeriod", dispatch.comparisonPeriod());
        body.put("generatedAt", dispatch.generatedAt().toString());
        body.put("triggerMode", dispatch.triggerMode());
        body.put("months", dispatch.metrics().months());
        if (dispatch.recipientEmails() != null && !dispatch.recipientEmails().isEmpty()) {
            body.put("recipientEmails", dispatch.recipientEmails());
        }
        if (dispatch.telegramChatIds() != null && !dispatch.telegramChatIds().isEmpty()) {
            body.put("telegramChatIds", dispatch.telegramChatIds());
        }
        return objectMapper.writeValueAsString(body);
    }
}
