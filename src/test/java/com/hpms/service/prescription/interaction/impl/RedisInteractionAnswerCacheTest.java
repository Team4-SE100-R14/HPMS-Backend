package com.hpms.service.prescription.interaction.impl;

import com.hpms.enums.DdiSeverity;
import com.hpms.service.prescription.interaction.IngredientPair;
import com.hpms.service.prescription.interaction.InteractionAnswer;
import com.hpms.service.prescription.rxcheck.RxCheckProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RedisInteractionAnswerCacheTest {

    private static final IngredientPair WARFARIN_ASPIRIN = new IngredientPair("Warfarin", "Aspirin");
    private static final IngredientPair PARACETAMOL_AMOXICILLIN = new IngredientPair("Paracetamol", "Amoxicillin");
    private static final InteractionAnswer SEVERE = InteractionAnswer.found(DdiSeverity.SEVERE, "High bleeding risk");

    @Mock private StringRedisTemplate redis;
    @Mock private ValueOperations<String, String> values;

    /** What the mocked Redis holds. */
    private final Map<String, String> entries = new HashMap<>();
    private RedisInteractionAnswerCache cache;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(values);
        doAnswer(call -> entries.put(call.getArgument(0), call.getArgument(1)))
                .when(values).set(anyString(), anyString(), any(Duration.class));
        when(values.multiGet(anyCollection())).thenAnswer(call -> {
            Collection<String> keys = call.getArgument(0);
            return Arrays.asList(keys.stream().map(entries::get).toArray(String[]::new));
        });
        cache = new RedisInteractionAnswerCache(redis, JsonMapper.builder().build(),
                new RxCheckProperties("https://rxcheck.test", "key", 2000, 2000, 5,
                        Duration.ofSeconds(30), Duration.ofSeconds(60), Duration.ofHours(24)));
    }

    @Test
    @DisplayName("Both kinds of answer are read back unchanged and kept for 24 hours; an unknown pair is a miss")
    void roundTrips() {
        cache.saveAnswers(Map.of(WARFARIN_ASPIRIN, SEVERE));
        cache.saveAnswers(Map.of(PARACETAMOL_AMOXICILLIN, InteractionAnswer.none()));

        assertThat(cache.findAnswers(List.of(WARFARIN_ASPIRIN, new IngredientPair("Warfarin", "Ibuprofen"),
                PARACETAMOL_AMOXICILLIN)))
                .containsOnly(Map.entry(WARFARIN_ASPIRIN, SEVERE),
                        Map.entry(PARACETAMOL_AMOXICILLIN, InteractionAnswer.none()));
        verify(values).set(anyString(), eq("{\"interactionFound\":false,\"severity\":null,\"description\":null}"),
                eq(Duration.ofHours(24)));
    }

    @Test
    @DisplayName("The order of the ingredients, their case and outer spaces do not matter")
    void pairOrderDoesNotMatter() {
        IngredientPair sameReversed = new IngredientPair(" ASPIRIN ", "warfarin");
        cache.saveAnswers(Map.of(WARFARIN_ASPIRIN, SEVERE));

        assertThat(cache.findAnswers(List.of(sameReversed))).containsEntry(sameReversed, SEVERE);
        assertThat(entries.keySet()).singleElement().asString().matches("hpms:drug-interaction:[0-9a-f]{64}");
    }

    @Test
    @DisplayName("Unreadable entries, or an interaction without a severity, are misses and never a pass")
    void unreadableEntriesAreMisses() {
        cache.saveAnswers(Map.of(WARFARIN_ASPIRIN, SEVERE));
        String key = entries.keySet().iterator().next();

        entries.put(key, "{not json");
        assertThat(cache.findAnswers(List.of(WARFARIN_ASPIRIN))).isEmpty();

        entries.put(key, "{\"interactionFound\":true,\"severity\":null,\"description\":\"x\"}");
        assertThat(cache.findAnswers(List.of(WARFARIN_ASPIRIN))).isEmpty();
    }

    @Test
    @DisplayName("An unreachable Redis is a miss on reading and is ignored on writing")
    void redisOutageIsIgnored() {
        RedisConnectionFailureException outage = new RedisConnectionFailureException("down");
        doThrow(outage).when(values).multiGet(anyCollection());
        doThrow(outage).when(values).set(anyString(), anyString(), any(Duration.class));

        assertThat(cache.findAnswers(List.of(WARFARIN_ASPIRIN))).isEmpty();
        assertThatNoException().isThrownBy(() -> cache.saveAnswers(Map.of(WARFARIN_ASPIRIN, SEVERE)));
    }

    @Test
    @DisplayName("Without pairs Redis is not asked")
    void noPairs() {
        assertThat(cache.findAnswers(List.of())).isEmpty();
        verifyNoInteractions(redis);
    }
}
