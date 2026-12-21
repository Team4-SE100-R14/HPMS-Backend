package com.hpms.service.prescription.interaction.impl;

import com.hpms.constant.RedisKeys;
import com.hpms.service.prescription.interaction.IngredientPair;
import com.hpms.service.prescription.interaction.InteractionAnswer;
import com.hpms.service.prescription.interaction.InteractionAnswerCache;
import com.hpms.service.prescription.rxcheck.RxCheckProperties;
import com.hpms.util.SecretTokenUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Keeps the answers in Redis, one JSON string per pair that expires by itself, shared by every node. Nothing in an
 * entry says which patient or prescription it was asked for.
 */
@Component
public class RedisInteractionAnswerCache implements InteractionAnswerCache {

    private static final Logger log = LoggerFactory.getLogger(RedisInteractionAnswerCache.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final Duration timeToLive;

    public RedisInteractionAnswerCache(StringRedisTemplate redis, ObjectMapper objectMapper,
                                       RxCheckProperties properties) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.timeToLive = properties.answerCacheTtl();
    }

    /** Reads all pairs in one round trip, so an unreachable Redis costs one timeout and not one for each pair. */
    @Override
    public Map<IngredientPair, InteractionAnswer> findAnswers(List<IngredientPair> pairs) {
        Map<IngredientPair, InteractionAnswer> answers = new HashMap<>();
        if (pairs.isEmpty()) {
            return answers;
        }
        try {
            List<String> entries = redis.opsForValue()
                    .multiGet(pairs.stream().map(RedisInteractionAnswerCache::keyOf).toList());
            if (entries == null) {
                return answers;
            }
            for (int i = 0; i < pairs.size(); i++) {
                InteractionAnswer answer = readEntry(entries.get(i));
                if (answer != null) {
                    answers.put(pairs.get(i), answer);
                }
            }
        } catch (RuntimeException unreachable) {
            log.warn("Interaction cache could not be read; looking the pairs up elsewhere: {}",
                    unreachable.toString());
        }
        return answers;
    }

    /** Stops at the first failure: the answers are in use already, and waiting for a dead Redis helps nobody. */
    @Override
    public void saveAnswers(Map<IngredientPair, InteractionAnswer> answers) {
        try {
            answers.forEach((pair, answer) -> redis.opsForValue()
                    .set(keyOf(pair), objectMapper.writeValueAsString(answer), timeToLive));
        } catch (RuntimeException unreachable) {
            log.warn("Interaction cache could not be written: {}", unreachable.toString());
        }
    }

    /** An entry that cannot be read counts as a miss; the next answer about the pair replaces it. */
    private InteractionAnswer readEntry(String json) {
        if (json == null) {
            return null;
        }
        try {
            return objectMapper.readValue(json, InteractionAnswer.class);
        } catch (RuntimeException unreadable) {
            log.warn("Ignored an unreadable entry of the interaction cache");
            return null;
        }
    }

    /** The key of a pair: a digest of both names in lower case, sorted, so that A + B and B + A share one entry. */
    private static String keyOf(IngredientPair pair) {
        String sortedNames = Stream.of(pair.ingredientA(), pair.ingredientB())
                .map(name -> name.strip().toLowerCase(Locale.ROOT))
                .sorted()
                .collect(Collectors.joining("|"));
        return RedisKeys.DRUG_INTERACTION + SecretTokenUtil.sha256Hex(sortedNames);
    }
}
