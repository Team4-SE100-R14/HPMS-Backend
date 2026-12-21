package com.hpms.service.prescription.rxcheck;

import tools.jackson.databind.ObjectMapper;
import com.hpms.enums.RxCheckLookupStatus;
import com.hpms.service.prescription.rxcheck.impl.HttpRxCheckClient;
import org.junit.jupiter.api.AfterEach;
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
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HttpRxCheckClientTest {

    @Mock
    private HttpClient httpClient;
    @Mock
    private HttpResponse<String> httpResponse;

    private HttpRxCheckClient client;
    private RxCheckCircuitBreaker circuitBreaker;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        RxCheckProperties properties = propertiesOf("https://api.rxcheck.dev", "test-key");
        circuitBreaker = new RxCheckCircuitBreaker(properties, Clock.systemUTC());
        client = new HttpRxCheckClient(properties, objectMapper, circuitBreaker, httpClient);
    }

    @AfterEach
    void clearInterruptFlag() {
        // The interrupted-lookup test must not leak its flag into the next test on this thread.
        Thread.interrupted();
    }

    // ------------------------------------------------------------------
    // Answers RxCheck gives
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Interaction found in RxCheck: parses severity, mechanism, significance and management")
    void interactionFound() throws Exception {
        givenRxCheckAnswers("""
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
                """);

        RxCheckLookup lookup = client.checkInteraction("warfarin", "aspirin");

        assertThat(lookup.status()).isEqualTo(RxCheckLookupStatus.INTERACTION_FOUND);
        RxCheckInteractionResult interaction = lookup.interaction();
        assertThat(interaction.found()).isTrue();
        assertThat(interaction.severity()).isEqualTo("major");
        assertThat(interaction.severityScore()).isEqualTo(4);
        assertThat(interaction.clinicalSignificance()).isEqualTo("High bleeding risk");
        assertThat(interaction.management()).isEqualTo("Monitor INR closely");
        assertThat(interaction.sources()).containsExactly("DDInter 2.0");
    }

    @Test
    @DisplayName("No record in RxCheck: a verified NO_INTERACTION, not an unavailable lookup")
    void noInteractionFound() throws Exception {
        givenRxCheckAnswers("""
                {
                  "status": "success",
                  "result_status": "no_record_found",
                  "interaction": null
                }
                """);

        RxCheckLookup lookup = client.checkInteraction("paracetamol", "amoxicillin");

        assertThat(lookup.status()).isEqualTo(RxCheckLookupStatus.NO_INTERACTION);
        assertThat(lookup.interaction()).isNull();
    }

    @Test
    @DisplayName("Interaction record flagged \"found\": false: NO_INTERACTION")
    void interactionRecordNotFound() throws Exception {
        givenRxCheckAnswers("""
                {"result_status": "interaction_found", "interaction": {"found": false}}
                """);

        assertThat(client.checkInteraction("warfarin", "aspirin").status())
                .isEqualTo(RxCheckLookupStatus.NO_INTERACTION);
    }

    @Test
    @DisplayName("Unknown result status (for example an unknown drug): UNAVAILABLE, the pair is unverified")
    void unknownResultStatusIsUnverified() throws Exception {
        givenRxCheckAnswers("""
                {"status": "success", "result_status": "drug_not_found"}
                """);

        assertThat(client.checkInteraction("warfarin", "unknownium").isUnavailable()).isTrue();
    }

    @Test
    @DisplayName("Interaction reported without its details: UNAVAILABLE rather than a silent pass")
    void interactionWithoutDetailsIsUnverified() throws Exception {
        givenRxCheckAnswers("""
                {"result_status": "interaction_found", "interaction": null}
                """);

        assertThat(client.checkInteraction("warfarin", "aspirin").isUnavailable()).isTrue();
    }

    @Test
    @DisplayName("Answer that is not JSON: UNAVAILABLE without throwing")
    void malformedAnswerIsUnverified() throws Exception {
        givenRxCheckAnswers("<html>Gateway error</html>");

        assertThat(client.checkInteraction("warfarin", "aspirin").isUnavailable()).isTrue();
    }

    // ------------------------------------------------------------------
    // The optional severity score
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Interaction with \"severity_score\": null is still reported, with no score")
    void interactionWithNullSeverityScore() throws Exception {
        givenRxCheckAnswers(interactionJson("\"severity_score\": null,"));

        RxCheckLookup lookup = client.checkInteraction("warfarin", "aspirin");

        assertThat(lookup.isInteractionFound()).isTrue();
        assertThat(lookup.interaction().severity()).isEqualTo("major");
        assertThat(lookup.interaction().severityScore()).isNull();
    }

    @Test
    @DisplayName("Interaction without a \"severity_score\" field is reported, with no score")
    void interactionWithoutSeverityScore() throws Exception {
        givenRxCheckAnswers(interactionJson(""));

        RxCheckLookup lookup = client.checkInteraction("warfarin", "aspirin");

        assertThat(lookup.isInteractionFound()).isTrue();
        assertThat(lookup.interaction().severityScore()).isNull();
    }

    @Test
    @DisplayName("Interaction with a non-numeric \"severity_score\" is reported, with no score")
    void interactionWithTextSeverityScore() throws Exception {
        givenRxCheckAnswers(interactionJson("\"severity_score\": \"high\","));

        RxCheckLookup lookup = client.checkInteraction("warfarin", "aspirin");

        assertThat(lookup.isInteractionFound()).isTrue();
        assertThat(lookup.interaction().severityScore()).isNull();
    }

    @Test
    @DisplayName("Interaction with a numeric \"severity_score\" keeps the score")
    void interactionWithNumericSeverityScore() throws Exception {
        givenRxCheckAnswers(interactionJson("\"severity_score\": 3,"));

        RxCheckLookup lookup = client.checkInteraction("warfarin", "aspirin");

        assertThat(lookup.isInteractionFound()).isTrue();
        assertThat(lookup.interaction().severityScore()).isEqualTo(3);
    }

    // ------------------------------------------------------------------
    // Failures: always UNAVAILABLE, never an exception
    // ------------------------------------------------------------------

    @Test
    @DisplayName("API returns HTTP 503: UNAVAILABLE without throwing")
    void serverErrorIsUnverified() throws Exception {
        when(httpResponse.statusCode()).thenReturn(503);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(httpResponse);

        assertThat(client.checkInteraction("drugA", "drugB").isUnavailable()).isTrue();
    }

    @Test
    @DisplayName("API rejects the key with HTTP 401: UNAVAILABLE without throwing")
    void unauthorizedIsUnverified() throws Exception {
        when(httpResponse.statusCode()).thenReturn(401);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(httpResponse);

        assertThat(client.checkInteraction("drugA", "drugB").isUnavailable()).isTrue();
    }

    @Test
    @DisplayName("Network failure: UNAVAILABLE without throwing")
    void networkFailureIsUnverified() throws Exception {
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new IOException("Connection refused"));

        assertThat(client.checkInteraction("drugA", "drugB").isUnavailable()).isTrue();
    }

    @Test
    @DisplayName("Read timeout: UNAVAILABLE without throwing")
    void timeoutIsUnverified() throws Exception {
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new HttpTimeoutException("request timed out"));

        assertThat(client.checkInteraction("drugA", "drugB").isUnavailable()).isTrue();
    }

    @Test
    @DisplayName("Interrupted lookup: UNAVAILABLE and the thread's interrupt flag is restored")
    void interruptedLookupRestoresFlag() throws Exception {
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new InterruptedException("shutting down"));

        assertThat(client.checkInteraction("drugA", "drugB").isUnavailable()).isTrue();
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
    }

    // ------------------------------------------------------------------
    // The circuit breaker
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Five server errors in a row: the sixth pair is UNAVAILABLE without a request")
    void stopsCallingAfterRepeatedServerErrors() throws Exception {
        givenRxCheckStatus(503);

        checkPairs(6);

        verify(httpClient, times(5)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    @DisplayName("Rate limit (HTTP 429): the next pair is UNAVAILABLE without a request")
    void pausesAfterRateLimit() throws Exception {
        givenRxCheckStatus(429);

        checkPairs(2);

        verify(httpClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    @DisplayName("Rejected requests (HTTP 404) show that RxCheck is up: calls go on")
    void keepsCallingAfterClientErrors() throws Exception {
        givenRxCheckStatus(404);

        checkPairs(6);

        verify(httpClient, times(6)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    // ------------------------------------------------------------------
    // Nothing to look up, or no way to look it up
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Blank or null drug names: NO_INTERACTION immediately, without an HTTP request")
    void blankInputs() {
        assertThat(client.checkInteraction(null, "aspirin").status()).isEqualTo(RxCheckLookupStatus.NO_INTERACTION);
        assertThat(client.checkInteraction("warfarin", "  ").status()).isEqualTo(RxCheckLookupStatus.NO_INTERACTION);
        verifyNoInteractions(httpClient);
    }

    @Test
    @DisplayName("API key is blank or null: UNAVAILABLE without an HTTP request")
    void missingApiKey() {
        HttpRxCheckClient blankKeyClient = new HttpRxCheckClient(
                propertiesOf("https://api.rxcheck.dev", ""), objectMapper, circuitBreaker, httpClient);
        HttpRxCheckClient nullKeyClient = new HttpRxCheckClient(
                propertiesOf("https://api.rxcheck.dev", null), objectMapper, circuitBreaker, httpClient);

        assertThat(blankKeyClient.checkInteraction("warfarin", "aspirin").isUnavailable()).isTrue();
        assertThat(nullKeyClient.checkInteraction("warfarin", "aspirin").isUnavailable()).isTrue();
        verifyNoInteractions(httpClient);
    }

    @Test
    @DisplayName("Base URL is blank or null: UNAVAILABLE without an HTTP request")
    void missingBaseUrl() {
        HttpRxCheckClient blankUrlClient = new HttpRxCheckClient(
                propertiesOf("  ", "test-key"), objectMapper, circuitBreaker, httpClient);
        HttpRxCheckClient nullUrlClient = new HttpRxCheckClient(
                propertiesOf(null, "test-key"), objectMapper, circuitBreaker, httpClient);

        assertThat(blankUrlClient.checkInteraction("warfarin", "aspirin").isUnavailable()).isTrue();
        assertThat(nullUrlClient.checkInteraction("warfarin", "aspirin").isUnavailable()).isTrue();
        verifyNoInteractions(httpClient);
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

    private static RxCheckProperties propertiesOf(String baseUrl, String apiKey) {
        return new RxCheckProperties(baseUrl, apiKey, 1000, 2000, 5,
                Duration.ofSeconds(30), Duration.ofSeconds(60), Duration.ofHours(24));
    }

    private void givenRxCheckStatus(int status) throws Exception {
        when(httpResponse.statusCode()).thenReturn(status);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(httpResponse);
    }

    /** Looks up this many pairs, none of which gets an answer. */
    private void checkPairs(int count) {
        for (int i = 0; i < count; i++) {
            assertThat(client.checkInteraction("drugA", "drugB").isUnavailable()).isTrue();
        }
    }
}
