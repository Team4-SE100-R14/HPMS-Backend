package com.hpms.service.prescription.rxcheck;

import tools.jackson.databind.ObjectMapper;
import com.hpms.service.prescription.rxcheck.impl.HttpRxCheckClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HttpRxCheckClientTest {

    @Mock
    private HttpClient httpClient;
    @Mock
    private HttpResponse<String> httpResponse;

    private HttpRxCheckClient client;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        RxCheckProperties properties = new RxCheckProperties("https://api.rxcheck.dev", "test-key", 1000, 2000);
        client = new HttpRxCheckClient(properties, objectMapper, httpClient);
    }

    @Test
    @DisplayName("Interaction found in RxCheck: parses severity, mechanism, significance and management")
    void interactionFound() throws Exception {
        String json = """
                {
                  "status": "success",
                  "result_status": "interaction_found",
                  "interaction": {
                    "found": true,
                    "severity": "major",
                    "severity_score": 4,
                    "mechanism": "Platelet inhibition",
                    "clinical_significance": "High bleeding risk",
                    "management": "Monitor INR closely",
                    "sources": ["DDInter 2.0"]
                  }
                }
                """;
        when(httpResponse.statusCode()).thenReturn(200);
        when(httpResponse.body()).thenReturn(json);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(httpResponse);

        Optional<RxCheckInteractionResult> result = client.checkInteraction("warfarin", "aspirin");

        assertThat(result).isPresent();
        assertThat(result.get().found()).isTrue();
        assertThat(result.get().severity()).isEqualTo("major");
        assertThat(result.get().clinicalSignificance()).isEqualTo("High bleeding risk");
        assertThat(result.get().management()).isEqualTo("Monitor INR closely");
        assertThat(result.get().sources()).containsExactly("DDInter 2.0");
    }

    @Test
    @DisplayName("Interaction with \"severity_score\": null is still reported, with no score")
    void interactionWithNullSeverityScore() throws Exception {
        givenRxCheckAnswers(interactionJson("\"severity_score\": null,"));

        Optional<RxCheckInteractionResult> result = client.checkInteraction("warfarin", "aspirin");

        assertThat(result).isPresent();
        assertThat(result.get().severity()).isEqualTo("major");
        assertThat(result.get().severityScore()).isNull();
    }

    @Test
    @DisplayName("Interaction without a \"severity_score\" field is reported, with no score")
    void interactionWithoutSeverityScore() throws Exception {
        givenRxCheckAnswers(interactionJson(""));

        Optional<RxCheckInteractionResult> result = client.checkInteraction("warfarin", "aspirin");

        assertThat(result).isPresent();
        assertThat(result.get().severityScore()).isNull();
    }

    @Test
    @DisplayName("Interaction with a non-numeric \"severity_score\" is reported, with no score")
    void interactionWithTextSeverityScore() throws Exception {
        givenRxCheckAnswers(interactionJson("\"severity_score\": \"high\","));

        Optional<RxCheckInteractionResult> result = client.checkInteraction("warfarin", "aspirin");

        assertThat(result).isPresent();
        assertThat(result.get().severityScore()).isNull();
    }

    @Test
    @DisplayName("Interaction with a numeric \"severity_score\" keeps the score")
    void interactionWithNumericSeverityScore() throws Exception {
        givenRxCheckAnswers(interactionJson("\"severity_score\": 3,"));

        Optional<RxCheckInteractionResult> result = client.checkInteraction("warfarin", "aspirin");

        assertThat(result).isPresent();
        assertThat(result.get().severityScore()).isEqualTo(3);
    }

    /** A "major" interaction answer; {@code scoreField} is inserted as is, with its trailing comma. */
    private static String interactionJson(String scoreField) {
        return """
                {
                  "status": "success",
                  "result_status": "interaction_found",
                  "interaction": {
                    "found": true,
                    "severity": "major",
                    %s
                    "clinical_significance": "High bleeding risk"
                  }
                }
                """.formatted(scoreField);
    }

    private void givenRxCheckAnswers(String json) throws Exception {
        when(httpResponse.statusCode()).thenReturn(200);
        when(httpResponse.body()).thenReturn(json);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(httpResponse);
    }

    @Test
    @DisplayName("No interaction found: returns empty Optional")
    void noInteractionFound() throws Exception {
        String json = """
                {
                  "status": "success",
                  "result_status": "no_record_found",
                  "interaction": null
                }
                """;
        when(httpResponse.statusCode()).thenReturn(200);
        when(httpResponse.body()).thenReturn(json);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(httpResponse);

        Optional<RxCheckInteractionResult> result = client.checkInteraction("paracetamol", "amoxicillin");

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("API returns non-200 error code: returns empty Optional without throwing")
    void apiErrorHandledGracefully() throws Exception {
        when(httpResponse.statusCode()).thenReturn(503);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(httpResponse);

        Optional<RxCheckInteractionResult> result = client.checkInteraction("drugA", "drugB");

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("Network timeout or IOException: returns empty Optional without throwing")
    void networkFailureHandledGracefully() throws Exception {
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new IOException("Connection timed out"));

        Optional<RxCheckInteractionResult> result = client.checkInteraction("drugA", "drugB");

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("Blank or null drug names: returns empty immediately without HTTP request")
    void blankInputs() {
        assertThat(client.checkInteraction(null, "aspirin")).isEmpty();
        assertThat(client.checkInteraction("warfarin", "  ")).isEmpty();
    }

    @Test
    @DisplayName("API key is blank or null: returns empty Optional without making HTTP request")
    void missingApiKey() {
        HttpRxCheckClient noKeyClient = new HttpRxCheckClient(
                new RxCheckProperties("https://api.rxcheck.dev", "", 1000, 2000), objectMapper, httpClient);
        assertThat(noKeyClient.checkInteraction("warfarin", "aspirin")).isEmpty();
    }

    @Test
    @DisplayName("Base URL is blank or null: returns empty Optional without making HTTP request")
    void missingBaseUrl() {
        HttpRxCheckClient blankUrlClient = new HttpRxCheckClient(
                new RxCheckProperties("  ", "test-key", 1000, 2000), objectMapper, httpClient);
        HttpRxCheckClient nullUrlClient = new HttpRxCheckClient(
                new RxCheckProperties(null, "test-key", 1000, 2000), objectMapper, httpClient);
        assertThat(blankUrlClient.checkInteraction("warfarin", "aspirin")).isEmpty();
        assertThat(nullUrlClient.checkInteraction("warfarin", "aspirin")).isEmpty();
    }
}
