package com.hpms.service.security.ticket;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.RedisKeys;
import com.hpms.dto.response.auth.StreamTicketResponse;
import com.hpms.enums.Role;
import com.hpms.enums.StreamType;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.security.ticket.impl.RedisStreamTicketService;
import com.hpms.service.security.token.TokenRevocationStore;
import com.hpms.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.oauth2.jwt.Jwt;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RedisStreamTicketServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T08:00:00Z");

    /** What Redis would hold, so that GETDEL really removes the entry. */
    private final Map<String, String> redisValues = new HashMap<>();
    private final Map<String, Duration> redisTtls = new HashMap<>();
    private final TokenRevocationStore revocationStore = mock(TokenRevocationStore.class);
    private final MutableClock clock = new MutableClock(NOW);
    private RedisStreamTicketService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        org.mockito.Mockito.doAnswer(call -> {
            redisValues.put(call.getArgument(0), call.getArgument(1));
            redisTtls.put(call.getArgument(0), call.getArgument(2));
            return null;
        }).when(values).set(anyString(), anyString(), eq(AuthConstants.STREAM_TICKET_TTL));
        when(values.getAndDelete(anyString())).thenAnswer(call -> redisValues.remove(call.<String>getArgument(0)));
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenReturn(values);
        service = new RedisStreamTicketService(redis, JsonMapper.builder().build(), revocationStore, clock);
    }

    private static Jwt token(Role role, List<String> wards) {
        return Jwt.withTokenValue("t").header("alg", "none").subject("usr_1")
                .claim(AuthConstants.CLAIM_ROLE, role.name())
                .claim(AuthConstants.CLAIM_SESSION_ID, "ses_1")
                .claim(AuthConstants.CLAIM_DEPARTMENT_IDS, wards)
                .issuedAt(NOW).expiresAt(NOW.plus(Duration.ofMinutes(15))).build();
    }

    @Test
    @DisplayName("A ticket should be 256 bits, valid for 30 seconds, and stored only as a hash")
    void issuesAStoredHashedTicket() {
        StreamTicketResponse response = service.issue(token(Role.NURSE, List.of("W1")), StreamType.ALERTS);

        assertThat(response.ticket()).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(response.expiresInSeconds()).isEqualTo(30);
        assertThat(redisValues).hasSize(1);
        String key = redisValues.keySet().iterator().next();
        assertThat(key).startsWith(RedisKeys.STREAM_TICKET).doesNotContain(response.ticket());
        assertThat(redisValues.get(key)).doesNotContain(response.ticket());
        assertThat(redisTtls.get(key)).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    @DisplayName("Two tickets should never be the same")
    void ticketsAreUnique() {
        Jwt nurse = token(Role.NURSE, List.of("W1"));

        assertThat(service.issue(nurse, StreamType.ALERTS).ticket())
                .isNotEqualTo(service.issue(nurse, StreamType.ALERTS).ticket());
    }

    @Test
    @DisplayName("A role that may not open the stream, or an alert stream without a ward, should be refused")
    void refusesWhatTheStreamWouldRefuse() {
        assertThatThrownBy(() -> service.issue(token(Role.RECEPTIONIST, List.of("W1")), StreamType.ALERTS))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getCode()).isEqualTo(SystemErrorCode.FORBIDDEN.code()));
        assertThatThrownBy(() -> service.issue(token(Role.PATIENT, List.of()), StreamType.ENCOUNTER_QUEUE))
                .isInstanceOf(AppException.class);
        assertThatThrownBy(() -> service.issue(token(Role.NURSE, List.of()), StreamType.ALERTS))
                .isInstanceOf(AppException.class);
        assertThat(redisValues).isEmpty();
    }

    @Test
    @DisplayName("Only a doctor should get a ticket for the paraclinical events")
    void paraclinicalEventsAreForDoctors() {
        assertThat(service.issue(token(Role.DOCTOR, List.of()), StreamType.PARACLINICAL_EVENTS).ticket()).isNotBlank();
        assertThatThrownBy(() -> service.issue(token(Role.NURSE, List.of("W1")), StreamType.PARACLINICAL_EVENTS))
                .isInstanceOf(AppException.class);
    }

    @Test
    @DisplayName("A receptionist with no department should still get a queue ticket")
    void queueTicketNeedsNoWard() {
        assertThat(service.issue(token(Role.RECEPTIONIST, List.of()), StreamType.ENCOUNTER_QUEUE).ticket())
                .isNotBlank();
    }

    @Test
    @DisplayName("Redeeming should rebuild the claims of the original token, with its expiry")
    void redeemRebuildsTheToken() {
        Jwt original = token(Role.NURSE, List.of("W1", "W2"));
        String ticket = service.issue(original, StreamType.ALERTS).ticket();
        clock.advance(Duration.ofSeconds(5));

        Jwt rebuilt = service.redeem(ticket, StreamType.ALERTS).orElseThrow();

        assertThat(rebuilt.getSubject()).isEqualTo("usr_1");
        assertThat(rebuilt.getClaimAsString(AuthConstants.CLAIM_ROLE)).isEqualTo("NURSE");
        assertThat(rebuilt.getClaimAsString(AuthConstants.CLAIM_SESSION_ID)).isEqualTo("ses_1");
        assertThat(rebuilt.getClaimAsStringList(AuthConstants.CLAIM_DEPARTMENT_IDS)).containsExactly("W1", "W2");
        assertThat(rebuilt.getExpiresAt()).isEqualTo(original.getExpiresAt());
    }

    @Test
    @DisplayName("A ticket should work once")
    void worksOnce() {
        String ticket = service.issue(token(Role.NURSE, List.of("W1")), StreamType.ALERTS).ticket();

        assertThat(service.redeem(ticket, StreamType.ALERTS)).isPresent();
        assertThat(service.redeem(ticket, StreamType.ALERTS)).isEmpty();
    }

    @Test
    @DisplayName("A ticket for one stream should not open the other, and is spent by the attempt")
    void isBoundToItsStream() {
        String ticket = service.issue(token(Role.NURSE, List.of("W1")), StreamType.ALERTS).ticket();

        assertThat(service.redeem(ticket, StreamType.ENCOUNTER_QUEUE)).isEmpty();
        assertThat(service.redeem(ticket, StreamType.ALERTS)).isEmpty();
    }

    @Test
    @DisplayName("An unknown ticket should be refused")
    void refusesUnknownTicket() {
        assertThat(service.redeem("nope", StreamType.ALERTS)).isEmpty();
    }

    @Test
    @DisplayName("A ticket whose access token has expired should be refused, so a ticket never extends a session")
    void refusesAfterTokenExpiry() {
        String ticket = service.issue(token(Role.NURSE, List.of("W1")), StreamType.ALERTS).ticket();
        clock.advance(Duration.ofMinutes(16));

        assertThat(service.redeem(ticket, StreamType.ALERTS)).isEmpty();
    }

    @Test
    @DisplayName("A ticket of a revoked session should be refused")
    void refusesRevokedSession() {
        String ticket = service.issue(token(Role.NURSE, List.of("W1")), StreamType.ALERTS).ticket();
        when(revocationStore.isSessionRevoked("ses_1")).thenReturn(true);

        Optional<Jwt> redeemed = service.redeem(ticket, StreamType.ALERTS);

        assertThat(redeemed).isEmpty();
    }
}
