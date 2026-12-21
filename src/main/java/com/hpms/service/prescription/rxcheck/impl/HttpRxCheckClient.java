package com.hpms.service.prescription.rxcheck.impl;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.hpms.service.prescription.rxcheck.RxCheckCircuitBreaker;
import com.hpms.service.prescription.rxcheck.RxCheckClient;
import com.hpms.service.prescription.rxcheck.RxCheckInteractionResult;
import com.hpms.service.prescription.rxcheck.RxCheckLookup;
import com.hpms.service.prescription.rxcheck.RxCheckProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * HTTP implementation of the RxCheck drug-drug interaction client (UC-PRES-04.4).
 * Communicates with the external RxCheck REST API using the JDK HttpClient.
 * Never breaks the prescribing workflow: timeouts, outages, HTTP errors, unexpected answers and missing configuration
 * are all reported as {@link RxCheckLookup#unavailable()}, which the safety check surfaces as an unverified pair
 * instead of mistaking it for a verified "no interaction". While the circuit breaker is open no request is sent.
 */
@Service
public class HttpRxCheckClient implements RxCheckClient {

    private static final Logger log = LoggerFactory.getLogger(HttpRxCheckClient.class);

    /** {@code result_status} values of the RxCheck answer this client understands; any other one is unverified. */
    private static final String STATUS_INTERACTION_FOUND = "interaction_found";
    private static final String STATUS_NO_RECORD_FOUND = "no_record_found";

    private static final int HTTP_OK = 200;
    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final int HTTP_SERVER_ERROR = 500;
    private static final int DEFAULT_TIMEOUT_MS = 2000;

    private final RxCheckProperties properties;
    private final ObjectMapper objectMapper;
    private final RxCheckCircuitBreaker circuitBreaker;
    private final HttpClient httpClient;

    @Autowired
    public HttpRxCheckClient(RxCheckProperties properties, ObjectMapper objectMapper,
                             RxCheckCircuitBreaker circuitBreaker) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.circuitBreaker = circuitBreaker;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(
                        properties.connectTimeoutMs() <= 0 ? DEFAULT_TIMEOUT_MS : properties.connectTimeoutMs()))
                .build();
    }

    /** Constructor allowing custom HttpClient injection for testing. */
    public HttpRxCheckClient(RxCheckProperties properties, ObjectMapper objectMapper,
                             RxCheckCircuitBreaker circuitBreaker, HttpClient httpClient) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.circuitBreaker = circuitBreaker;
        this.httpClient = httpClient;
    }

    @Override
    public RxCheckLookup checkInteraction(String drug1, String drug2) {
        if (drug1 == null || drug2 == null || drug1.isBlank() || drug2.isBlank()) {
            // Nothing to look up: a blank ingredient cannot interact with anything.
            return RxCheckLookup.noInteraction();
        }
        if (properties.baseUrl() == null || properties.baseUrl().isBlank()) {
            log.warn("RxCheck base URL is not configured; interaction of '{}' and '{}' is unverified", drug1, drug2);
            return RxCheckLookup.unavailable();
        }
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            log.warn("RxCheck API key is not configured; interaction of '{}' and '{}' is unverified", drug1, drug2);
            return RxCheckLookup.unavailable();
        }
        if (!circuitBreaker.tryAcquireCall()) {
            log.debug("RxCheck is not called now; interaction of '{}' and '{}' is unverified", drug1, drug2);
            return RxCheckLookup.unavailable();
        }
        return askRxCheck(drug1, drug2);
    }

    /**
     * Sends the request and tells the circuit breaker how RxCheck did. Any answer that is neither a server error nor
     * a rate limit shows that RxCheck is up, even when it is of no use for this pair.
     */
    private RxCheckLookup askRxCheck(String drug1, String drug2) {
        HttpResponse<String> response;
        try {
            response = httpClient.send(buildRequest(drug1, drug2), HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            circuitBreaker.recordAbandoned();
            log.warn("RxCheck lookup for drugs '{}' and '{}' was interrupted", drug1, drug2);
            return RxCheckLookup.unavailable();
        } catch (Exception exception) {
            circuitBreaker.recordFailure();
            log.warn("Failed to check interaction with RxCheck for drugs '{}' and '{}': {}",
                    drug1, drug2, exception.getMessage());
            return RxCheckLookup.unavailable();
        }

        int statusCode = response.statusCode();
        if (statusCode == HTTP_TOO_MANY_REQUESTS) {
            circuitBreaker.recordRateLimited();
        } else if (statusCode >= HTTP_SERVER_ERROR) {
            circuitBreaker.recordFailure();
        } else {
            circuitBreaker.recordSuccess();
        }
        if (statusCode != HTTP_OK) {
            log.warn("RxCheck API returned HTTP status {} for drugs '{}' and '{}'", statusCode, drug1, drug2);
            return RxCheckLookup.unavailable();
        }
        return readAnswer(response.body(), drug1, drug2);
    }

    /** An answer that cannot be read leaves the pair unverified. */
    private RxCheckLookup readAnswer(String body, String drug1, String drug2) {
        try {
            return parseAnswer(objectMapper.readTree(body), drug1, drug2);
        } catch (RuntimeException unreadable) {
            log.warn("RxCheck sent an unreadable answer for drugs '{}' and '{}'", drug1, drug2);
            return RxCheckLookup.unavailable();
        }
    }

    private HttpRequest buildRequest(String drug1, String drug2) {
        String encodedDrug1 = URLEncoder.encode(drug1.trim(), StandardCharsets.UTF_8);
        String encodedDrug2 = URLEncoder.encode(drug2.trim(), StandardCharsets.UTF_8);
        String endpointUrl = "%s/v1/interactions?drug1=%s&drug2=%s".formatted(
                properties.baseUrl().strip().replaceAll("/+$", ""), encodedDrug1, encodedDrug2);

        int timeoutMs = properties.readTimeoutMs() <= 0 ? DEFAULT_TIMEOUT_MS : properties.readTimeoutMs();
        return HttpRequest.newBuilder()
                .uri(URI.create(endpointUrl))
                .header("X-API-Key", properties.apiKey())
                .header("Accept", "application/json")
                .timeout(Duration.ofMillis(timeoutMs))
                .GET()
                .build();
    }

    /**
     * Turns a 200 answer into a lookup result. Only the two answers RxCheck documents are trusted: "no record"
     * is a verified absence, "interaction found" with its details is a hit. Anything else (an unknown status, for
     * example a drug RxCheck does not know, or a hit without details) leaves the pair unverified.
     */
    private RxCheckLookup parseAnswer(JsonNode rootNode, String drug1, String drug2) {
        String resultStatus = rootNode.path("result_status").asString("");
        if (STATUS_NO_RECORD_FOUND.equalsIgnoreCase(resultStatus)) {
            return RxCheckLookup.noInteraction();
        }
        if (!STATUS_INTERACTION_FOUND.equalsIgnoreCase(resultStatus)) {
            log.warn("RxCheck answered '{}' for drugs '{}' and '{}'; the pair is unverified",
                    resultStatus, drug1, drug2);
            return RxCheckLookup.unavailable();
        }

        JsonNode interactionNode = rootNode.path("interaction");
        if (interactionNode.isMissingNode() || interactionNode.isNull()) {
            log.warn("RxCheck reported an interaction for drugs '{}' and '{}' without its details", drug1, drug2);
            return RxCheckLookup.unavailable();
        }
        if (!interactionNode.path("found").asBoolean(true)) {
            return RxCheckLookup.noInteraction();
        }

        List<String> sourcesList = new ArrayList<>();
        JsonNode sourcesNode = interactionNode.path("sources");
        if (sourcesNode.isArray()) {
            for (JsonNode sourceItem : sourcesNode) {
                sourcesList.add(sourceItem.asString(""));
            }
        }

        return RxCheckLookup.interactionFound(new RxCheckInteractionResult(
                true,
                interactionNode.path("severity").asString("moderate"),
                readOptionalInt(interactionNode, "severity_score"),
                interactionNode.path("mechanism").asString(""),
                interactionNode.path("clinical_significance").asString(""),
                interactionNode.path("management").asString(""),
                sourcesList));
    }

    /**
     * Reads an optional integer field. A missing field, an explicit {@code null} or a non-numeric value all give
     * {@code null}: the score is only informative, and a strict read (Jackson 3 {@code asInt()} throws on
     * {@code null}) would make the whole interaction be dropped as if RxCheck had not reported it.
     */
    private static Integer readOptionalInt(JsonNode parent, String fieldName) {
        JsonNode valueNode = parent.path(fieldName);
        return valueNode.isNumber() ? valueNode.asInt() : null;
    }
}
