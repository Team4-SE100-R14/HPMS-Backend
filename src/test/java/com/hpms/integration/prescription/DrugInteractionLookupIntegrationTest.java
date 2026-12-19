package com.hpms.integration.prescription;

import com.hpms.constant.RedisKeys;
import com.hpms.dto.response.prescription.SafetyCheckResponse.DdiConflictItem;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.prescription.DrugInteractionRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.prescription.interaction.DrugInteractionFinder;
import com.hpms.service.prescription.interaction.IngredientPair;
import com.hpms.service.prescription.interaction.InteractionAnswerCache;
import com.hpms.service.prescription.interaction.InteractionFindings;
import com.hpms.service.prescription.interaction.impl.DrugInteractionFinderImpl;
import com.hpms.service.prescription.rxcheck.RxCheckCircuitBreaker;
import com.hpms.service.prescription.rxcheck.RxCheckProperties;
import com.hpms.service.prescription.rxcheck.impl.HttpRxCheckClient;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The lookup of drug interactions against a real Redis and a real PostgreSQL, with a local HTTP server in the place
 * of RxCheck that counts the requests it gets.
 */
class DrugInteractionLookupIntegrationTest extends AbstractIntegrationTest {

    private static final List<String> THREE_INGREDIENTS = List.of("Warfarin", "Aspirin", "Paracetamol");
    private static final String ASPIRIN_ANSWER = """
            {"result_status": "interaction_found", "interaction": {"found": true, "severity": "major",
             "severity_score": 4, "clinical_significance": "High bleeding risk"}}
            """;
    private static final String NO_RECORD_ANSWER = """
            {"result_status": "no_record_found", "interaction": null}
            """;

    @Autowired private InteractionAnswerCache answerCache;
    @Autowired private DrugInteractionRepository interactionRepository;
    @Autowired private CodeGenerator codeGenerator;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private StringRedisTemplate redis;

    private final AtomicInteger requests = new AtomicInteger();
    private volatile boolean rxCheckIsDown;
    private HttpServer rxCheck;
    private DrugInteractionFinder finder;

    @BeforeEach
    void startRxCheck() throws IOException {
        rxCheck = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        rxCheck.createContext("/v1/interactions", this::answer);
        rxCheck.start();
        RxCheckProperties properties = new RxCheckProperties(
                "http://127.0.0.1:" + rxCheck.getAddress().getPort(), "test-key", 2000, 2000, 5,
                Duration.ofMinutes(10), Duration.ofMinutes(10), Duration.ofHours(24));
        HttpRxCheckClient client = new HttpRxCheckClient(properties, objectMapper,
                new RxCheckCircuitBreaker(properties, Clock.systemUTC()));
        finder = new DrugInteractionFinderImpl(answerCache, interactionRepository, client, codeGenerator,
                transactionManager);
    }

    @AfterEach
    void stopRxCheck() {
        rxCheck.stop(0);
    }

    @Test
    @DisplayName("The first check asks RxCheck, the second is answered by Redis even though RxCheck went down")
    void secondCheckIsAnsweredByRedis() {
        InteractionFindings first = finder.findInteractions(THREE_INGREDIENTS);

        assertThat(first.conflicts()).containsExactly(new DdiConflictItem(
                "Warfarin", "Aspirin", "SEVERE", "High bleeding risk", "rxcheck / external"));
        assertThat(first.unverifiedPairs()).isEmpty();
        assertThat(requests).hasValue(3);
        assertThat(interactionRepository.findByPair("Aspirin", "Warfarin")).isPresent();
        assertThat(interactionRepository.count()).isEqualTo(1);
        assertThat(cachedKeys()).hasSize(3).allSatisfy(key ->
                assertThat(redis.getExpire(key)).isBetween(86_000L, 86_400L));

        rxCheckIsDown = true;
        InteractionFindings second = finder.findInteractions(THREE_INGREDIENTS);

        assertThat(second).isEqualTo(first);
        assertThat(requests).hasValue(3);
    }

    @Test
    @DisplayName("After the cache time the internal table still knows the interaction without RxCheck")
    void internalTableAnswersAfterTheCache() {
        finder.findInteractions(THREE_INGREDIENTS);
        redis.delete(cachedKeys());
        rxCheckIsDown = true;

        InteractionFindings findings = finder.findInteractions(THREE_INGREDIENTS);

        assertThat(findings.conflicts()).containsExactly(new DdiConflictItem(
                "Warfarin", "Aspirin", "SEVERE", "High bleeding risk", "internal / cache"));
        assertThat(findings.unverifiedPairs()).containsExactly(new IngredientPair("Warfarin", "Paracetamol"),
                new IngredientPair("Aspirin", "Paracetamol"));
        assertThat(cachedKeys()).isEmpty();
    }

    @Test
    @DisplayName("While RxCheck is down, six pairs cost five requests and the next check costs none")
    void breakerStopsTheRequests() {
        rxCheckIsDown = true;
        List<String> fourIngredients = List.of("Warfarin", "Aspirin", "Paracetamol", "Omeprazole");

        assertThat(finder.findInteractions(fourIngredients).unverifiedPairs()).hasSize(6);
        assertThat(requests).hasValue(5);

        assertThat(finder.findInteractions(fourIngredients).unverifiedPairs()).hasSize(6);
        assertThat(requests).hasValue(5);
        assertThat(cachedKeys()).isEmpty();
    }

    private Set<String> cachedKeys() {
        return redis.keys(RedisKeys.DRUG_INTERACTION + "*");
    }

    /** Only warfarin and aspirin interact. */
    private void answer(HttpExchange exchange) throws IOException {
        requests.incrementAndGet();
        String query = exchange.getRequestURI().getQuery().toLowerCase();
        boolean interacts = query.contains("warfarin") && query.contains("aspirin");
        byte[] body = (interacts ? ASPIRIN_ANSWER : NO_RECORD_ANSWER).getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(rxCheckIsDown ? 503 : 200, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}
