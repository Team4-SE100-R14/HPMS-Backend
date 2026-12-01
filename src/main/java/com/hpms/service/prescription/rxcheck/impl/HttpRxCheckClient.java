package com.hpms.service.prescription.rxcheck.impl;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.hpms.service.prescription.rxcheck.RxCheckClient;
import com.hpms.service.prescription.rxcheck.RxCheckInteractionResult;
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
import java.util.Optional;

/**
 * HTTP implementation of the RxCheck drug-drug interaction client (UC-PRES-04.4).
 * Communicates with the external RxCheck REST API using Java 21 HttpClient.
 * Gracefully handles timeouts and outages by returning empty results instead of breaking the clinical prescribing workflow.
 */
@Service
public class HttpRxCheckClient implements RxCheckClient {

    private static final Logger log = LoggerFactory.getLogger(HttpRxCheckClient.class);
    private static final String STATUS_INTERACTION_FOUND = "interaction_found";

    private final RxCheckProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Autowired
    public HttpRxCheckClient(RxCheckProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.connectTimeoutMs() <= 0 ? 3000 : properties.connectTimeoutMs()))
                .build();
    }

    /** Constructor allowing custom HttpClient injection for testing. */
    public HttpRxCheckClient(RxCheckProperties properties, ObjectMapper objectMapper, HttpClient httpClient) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
    }

    @Override
    public Optional<RxCheckInteractionResult> checkInteraction(String drug1, String drug2) {
        if (drug1 == null || drug2 == null || drug1.isBlank() || drug2.isBlank()) {
            return Optional.empty();
        }
        if (properties.baseUrl() == null || properties.baseUrl().isBlank()) {
            log.info("RxCheck base URL is not configured; skipping external interaction lookup for '{}' and '{}'",
                    drug1, drug2);
            return Optional.empty();
        }
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            log.info("RxCheck API key is not configured; skipping external interaction lookup for '{}' and '{}'",
                    drug1, drug2);
            return Optional.empty();
        }
        try {
            String encodedDrug1 = URLEncoder.encode(drug1.trim(), StandardCharsets.UTF_8);
            String encodedDrug2 = URLEncoder.encode(drug2.trim(), StandardCharsets.UTF_8);
            String endpointUrl = "%s/v1/interactions?drug1=%s&drug2=%s".formatted(
                    properties.baseUrl().strip().replaceAll("/+$", ""), encodedDrug1, encodedDrug2);

            int timeoutMs = properties.readTimeoutMs() <= 0 ? 5000 : properties.readTimeoutMs();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpointUrl))
                    .header("X-API-Key", properties.apiKey())
                    .header("Accept", "application/json")
                    .timeout(Duration.ofMillis(timeoutMs))
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.warn("RxCheck API returned HTTP status {} for drugs '{}' and '{}'",
                        response.statusCode(), drug1, drug2);
                return Optional.empty();
            }

            JsonNode rootNode = objectMapper.readTree(response.body());
            String resultStatus = rootNode.path("result_status").asString("");
            if (!STATUS_INTERACTION_FOUND.equalsIgnoreCase(resultStatus)) {
                return Optional.empty();
            }

            JsonNode interactionNode = rootNode.path("interaction");
            if (interactionNode.isMissingNode() || interactionNode.isNull()) {
                return Optional.empty();
            }

            boolean isFound = interactionNode.path("found").asBoolean(true);
            if (!isFound) {
                return Optional.empty();
            }

            String severity = interactionNode.path("severity").asString("moderate");
            Integer severityScore = readOptionalInt(interactionNode, "severity_score");
            String mechanism = interactionNode.path("mechanism").asString("");
            String clinicalSignificance = interactionNode.path("clinical_significance").asString("");
            String management = interactionNode.path("management").asString("");

            List<String> sourcesList = new ArrayList<>();
            JsonNode sourcesNode = interactionNode.path("sources");
            if (sourcesNode.isArray()) {
                for (JsonNode sourceItem : sourcesNode) {
                    sourcesList.add(sourceItem.asString(""));
                }
            }

            return Optional.of(new RxCheckInteractionResult(
                    true,
                    severity,
                    severityScore,
                    mechanism,
                    clinicalSignificance,
                    management,
                    sourcesList
            ));
        } catch (Exception exception) {
            log.warn("Failed to check interaction with RxCheck for drugs '{}' and '{}': {}",
                    drug1, drug2, exception.getMessage());
            return Optional.empty();
        }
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
